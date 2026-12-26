param([string]$ScratchRoot = [IO.Path]::GetTempPath())
$ErrorActionPreference='Stop'
$package=Split-Path $PSScriptRoot
$fixture=Join-Path ([IO.Path]::GetFullPath($ScratchRoot)) ('gold-rws-render-'+[Guid]::NewGuid())
New-Item -ItemType Directory -Path $fixture | Out-Null
try {
    $settingsPath=Join-Path $fixture 'settings.json'; $outputPath=Join-Path $fixture 'jobs.rendered.json'
    $settings=Get-Content -Raw (Join-Path $package 'settings.example.json') | ConvertFrom-Json
    $settings.namespace='fixture';$settings.image='fixture/database-jobs:tested'
    $settings.cdbPublicationReaderSecret='cdb-gold-reader';$settings.credentialsSecret='gold-writer';$settings.publicationReaderSecret='gold-reader';$settings.rwsCredentialsSecret='rws-runner';$settings.caConfigMap='ca-fixture'
    $settings.rwsS3RoleArn='arn:aws:iam::123456789012:role/rws-s3-fixture'
    foreach ($key in @('cdbCredentialsSecret','cdbServiceAccountName','pdpaCredentialsSecret','pdpaServiceAccountName',
        'cdbS3Bucket','cdbS3Region','cdbS3RoleArn')) { $settings.PSObject.Properties.Remove($key) }
    $settings | ConvertTo-Json -Depth 5 | Set-Content $settingsPath
    & (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath | Out-Null
    $bundle=Get-Content -Raw $outputPath | ConvertFrom-Json
    $jobs=@($bundle.items | Where-Object kind -eq 'CronJob')
    if ($bundle.kind -ne 'List' -or $jobs.Count -ne 2) {throw 'Expected one CronJob per database.'}
    foreach ($job in $jobs) {
        $pod=$job.spec.jobTemplate.spec.template.spec
        if (-not $job.spec.suspend -or $job.spec.timeZone -ne 'Asia/Singapore' -or $job.spec.concurrencyPolicy -ne 'Forbid' -or
            $pod.containers.Count -ne 1 -or $pod.automountServiceAccountToken -ne $false -or
            ($pod.volumes | Where-Object name -eq 'database-ca').configMap.name -ne 'ca-fixture') {throw 'Unsafe job defaults.'}
    }
    $gold=$jobs | Where-Object {$_.metadata.name -eq 'gold-daily-refresh'}
    $inh=$jobs | Where-Object {$_.metadata.name -eq 'inhousesystems-daily-processing'}
    $goldPod=$gold.spec.jobTemplate.spec.template.spec;$inhPod=$inh.spec.jobTemplate.spec.template.spec
    $goldEnv=$goldPod.containers[0].env;$inhEnv=$inhPod.containers[0].env
    $workerConfig=$bundle.items | Where-Object { $_.kind -eq 'ConfigMap' -and $_.metadata.name -eq 'gold-refresh-worker' }
    $worker=($workerConfig.data.'spec.json' | ConvertFrom-Json).template.spec
    $workerEnv=$worker.containers[0].env
    $rwsAccount=$bundle.items | Where-Object { $_.kind -eq 'ServiceAccount' -and $_.metadata.name -eq $inhPod.serviceAccountName }
    if (($inhEnv | Where-Object name -eq 'RWS_S3_BUCKET').value -ne '360-clients' -or
        ($inhEnv | Where-Object name -eq 'RWS_S3_REGION').value -ne 'ap-southeast-1' -or
        ($inhEnv | Where-Object name -eq 'RWS_S3_INBOUND_PREFIX').value -cne 'inbound/RWS' -or
        ($inhEnv | Where-Object name -eq 'RWS_S3_OUTBOUND_PREFIX').value -cne 'outbound/RWS' -or
        ($goldEnv | Where-Object name -like 'RWS_S3_*') -or
        $rwsAccount.metadata.annotations.'eks.amazonaws.com/role-arn' -ne $settings.rwsS3RoleArn -or
        ($inhPod.volumes | Where-Object name -eq 'tmp').emptyDir.sizeLimit -ne '256Mi') {throw 'RWS S3 configuration failed.'}
    if ($gold.spec.schedule -ne '0 10 * * 1-5' -or $goldPod.containers[0].args[1] -ne 'coordinate' -or
        $worker.containers[0].args[1] -ne 'gold' -or $worker.serviceAccountName -ne $settings.goldServiceAccountName -or
        $goldPod.serviceAccountName -ne $settings.goldCoordinatorServiceAccountName -or
        ($worker.volumes | Where-Object name -in @('job-dispatch','gold-worker-spec')) -or
        ($workerEnv | Where-Object name -eq 'GOLD_PUBLICATION_DATABASE_URL') -or
        ($workerEnv | Where-Object name -eq 'CLIENT_DATA_ADMIN_URL').valueFrom.secretKeyRef.name -ne 'gold-writer' -or
        ($goldEnv | Where-Object name -in @('CLIENT_DATA_ADMIN_URL','REDSHIFT_PASSWORD')) -or
        ($goldEnv | Where-Object name -eq 'GOLD_PUBLICATION_DATABASE_URL').valueFrom.secretKeyRef.name -ne 'gold-reader' -or
        $inhPod.containers[0].args[1] -ne 'inhousesystems' -or
        ($goldEnv | Where-Object name -eq 'RWS_PROCESSING_DATABASE_URL') -or
        ($inhEnv | Where-Object name -eq 'CLIENT_DATA_ADMIN_URL') -or
        ($inhEnv | Where-Object name -eq 'REDSHIFT_PASSWORD') -or
        ($inhEnv | Where-Object name -eq 'GOLD_PUBLICATION_DATABASE_URL').valueFrom.secretKeyRef.name -ne 'gold-reader' -or
        ($inhEnv | Where-Object name -eq 'RWS_PROCESSING_DATABASE_URL').valueFrom.secretKeyRef.name -ne 'rws-runner' -or
        -not ($goldPod.volumes | Where-Object name -eq 'job-dispatch') -or
        ($inhPod.volumes | Where-Object name -eq 'job-dispatch') -or
        $goldPod.serviceAccountName -eq $inhPod.serviceAccountName) {throw 'Credential/API isolation failed.'}
    $role=$bundle.items | Where-Object kind -eq 'Role'
    if (($role.rules[0].resourceNames -join ',') -ne 'inhousesystems-daily-processing' -or
        ($role.rules[1].verbs -join ',') -ne 'create,get,list,watch' -or $role.rules.Count -ne 2 -or
        @($bundle.items | Where-Object kind -eq 'ClusterRole').Count -ne 0) {throw 'Dispatch RBAC must remain namespace-scoped.'}
    foreach ($badSetting in @('image','publicationReaderSecret','goldCoordinatorServiceAccountName','rwsCredentialsSecret','caConfigMap','runAsUser','rwsS3Bucket','rwsS3Region','rwsS3RoleArn')) {
        $original=$settings.$badSetting
        $settings.$badSetting=$(if ($badSetting -eq 'image') {'fixture/jobs:latest'} elseif ($badSetting -eq 'runAsUser') {0} else {'REPLACE_ME'})
        $settings | ConvertTo-Json -Depth 5 | Set-Content $settingsPath
        $refused=$false
        try {& (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath | Out-Null} catch {$refused=$true}
        if (-not $refused) {throw "Invalid setting accepted: $badSetting"}
        $settings.$badSetting=$original
    }
    $settings.publicationReaderSecret=$settings.credentialsSecret
    $settings | ConvertTo-Json -Depth 5 | Set-Content $settingsPath
    $refused=$false
    try {& (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath | Out-Null} catch {$refused=$true}
    if (-not $refused) {throw 'Writer/reader secrets must not be combined.'}
    $settings.publicationReaderSecret='gold-reader'
    $settings | Add-Member -NotePropertyName cdbCredentialsSecret -NotePropertyValue 'cdb-runner'
    $settings | Add-Member -NotePropertyName cdbServiceAccountName -NotePropertyValue 'cdb-batch-service'
    $settings | ConvertTo-Json -Depth 5 | Set-Content $settingsPath
    & (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath | Out-Null
    $bundle=Get-Content -Raw $outputPath | ConvertFrom-Json
    $jobs=@($bundle.items | Where-Object kind -eq 'CronJob')
    $cdb=$jobs | Where-Object {$_.metadata.name -eq 'cdb-daily-processing'}
    $gold=$jobs | Where-Object {$_.metadata.name -eq 'gold-daily-refresh'}
    $cdbPod=$cdb.spec.jobTemplate.spec.template.spec
    $cdbEnv=$cdbPod.containers[0].env
    if ($jobs.Count -ne 3 -or -not $cdb.spec.suspend -or $cdbPod.containers[0].args[1] -ne 'cdb' -or
        $cdbPod.automountServiceAccountToken -ne $false -or $cdbPod.serviceAccountName -ne 'cdb-batch-service' -or
        ($cdbEnv | Where-Object name -eq 'GOLD_PUBLICATION_DATABASE_URL').valueFrom.secretKeyRef.name -ne 'cdb-gold-reader' -or
        ($cdbEnv | Where-Object name -eq 'DATABASE_ROLE_PREFIX').value -ne 'uat_' -or
        ($cdbEnv | Where-Object name -eq 'CDB_PROCESSING_DATABASE_URL').valueFrom.secretKeyRef.name -ne 'cdb-runner' -or
        ($gold.spec.jobTemplate.spec.template.spec.containers[0].env | Where-Object name -eq 'CDB_DAILY_DISPATCH').value -ne 'true' -or
        ($cdbEnv | Where-Object name -in @('CLIENT_DATA_ADMIN_URL','RWS_PROCESSING_DATABASE_URL','REDSHIFT_PASSWORD'))) {
        throw 'CDB dispatch or credential isolation failed.'
    }
    foreach ($entry in @{
        pdpaCredentialsSecret='pdpa-runner';pdpaServiceAccountName='pdpa-batch-service';
        cdbS3Bucket='fixture-cdb';cdbS3Region='ap-southeast-1';
        cdbS3RoleArn='arn:aws:iam::123456789012:role/cdb-s3-fixture'
    }.GetEnumerator()) {
        $settings | Add-Member -NotePropertyName $entry.Key -NotePropertyValue $entry.Value
    }
    $settings | ConvertTo-Json -Depth 5 | Set-Content $settingsPath
    & (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath | Out-Null
    $bundle=Get-Content -Raw $outputPath | ConvertFrom-Json
    $jobs=@($bundle.items | Where-Object kind -eq 'CronJob')
    $cdbPod=($jobs | Where-Object {$_.metadata.name -eq 'cdb-daily-processing'}).spec.jobTemplate.spec.template.spec
    $pdpaPod=($jobs | Where-Object {$_.metadata.name -eq 'pdpa-daily-processing'}).spec.jobTemplate.spec.template.spec
    $cdbEnv=$cdbPod.containers[0].env
    $pdpaEnv=$pdpaPod.containers[0].env
    $cdbAccount=$bundle.items | Where-Object { $_.kind -eq 'ServiceAccount' -and $_.metadata.name -eq $cdbPod.serviceAccountName }
    $cdbRole=$bundle.items | Where-Object { $_.kind -eq 'Role' -and $_.metadata.name -eq 'cdb-dispatch-pdpa' }
    $gold=($jobs | Where-Object {$_.metadata.name -eq 'gold-daily-refresh'})
    $goldRole=$bundle.items | Where-Object { $_.kind -eq 'Role' -and $_.metadata.name -eq 'gold-dispatch-inhousesystems' }
    if ($jobs.Count -ne 4 -or ($jobs | Where-Object { -not $_.spec.suspend }) -or
        ($gold.spec.jobTemplate.spec.template.spec.containers[0].env | Where-Object name -eq 'PDPA_DAILY_DISPATCH').value -ne 'true' -or
        $gold.spec.jobTemplate.spec.activeDeadlineSeconds -ne 18000 -or
        ($goldRole.rules[0].resourceNames -join ',') -ne 'inhousesystems-daily-processing,cdb-daily-processing,pdpa-daily-processing' -or
        ($cdbEnv | Where-Object name -eq 'CDB_S3_OUTBOUND_PREFIX').value -cne 'outbound/CDB' -or
        ($cdbEnv | Where-Object name -eq 'CDB_S3_BUCKET').value -ne 'fixture-cdb' -or
        ($cdbEnv | Where-Object name -in @('PDPA_PROCESSING_DATABASE_URL','PDPA_DAILY_DISPATCH')) -or
        ($pdpaEnv | Where-Object name -eq 'PDPA_PROCESSING_DATABASE_URL').valueFrom.secretKeyRef.name -ne 'pdpa-runner' -or
        ($pdpaEnv | Where-Object name -like '*_S3_*') -or
        ($cdbPod.volumes | Where-Object name -eq 'job-dispatch') -or
        ($pdpaPod.volumes | Where-Object name -eq 'job-dispatch') -or
        $cdbAccount.metadata.annotations.'eks.amazonaws.com/role-arn' -ne $settings.cdbS3RoleArn -or
        $cdbRole.rules.Count -ne 0 -or
        ($cdbPod.volumes | Where-Object name -eq 'tmp').emptyDir.sizeLimit -ne '256Mi') {
        throw 'Full dispatch, CDB file delivery or PDPA isolation failed.'
    }
    $settings.cdbS3RoleArn=$settings.rwsS3RoleArn
    $settings | ConvertTo-Json -Depth 5 | Set-Content $settingsPath
    $refused=$false
    try {& (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath | Out-Null} catch {$refused=$true}
    if (-not $refused) {throw 'CDB and RWS must use distinct S3 roles.'}
    $settings.cdbS3RoleArn='arn:aws:iam::123456789012:role/cdb-s3-fixture'
    $settings | ConvertTo-Json -Depth 5 | Set-Content $settingsPath
    foreach ($component in @('Gold','Rws','Cdb','Pdpa')) {
        & (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath -Component $component | Out-Null
        $items=(Get-Content -Raw $outputPath | ConvertFrom-Json).items
        $one=@($items | Where-Object kind -eq 'CronJob')
        $stageRoles=@($items | Where-Object kind -eq 'Role')
        $pod=$one[0].spec.jobTemplate.spec.template.spec
        $expectedMode=switch ($component) { 'Rws' { 'inhousesystems' } default { $component.ToLowerInvariant() } }
        if ($one.Count -ne 1 -or @($items | Where-Object kind -eq 'ServiceAccount').Count -ne 1 -or
            -not $one[0].spec.suspend -or $pod.containers[0].args[1] -ne $expectedMode -or
            ($pod.volumes | Where-Object name -eq 'job-dispatch') -or ($stageRoles | Where-Object { $_.rules.Count })) {
            throw "Stage $component must render only itself without downstream API grants."
        }
    }
    & (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath -Component Gold -DispatchRws -EnableGoldSchedule | Out-Null
    $items=(Get-Content -Raw $outputPath | ConvertFrom-Json).items
    $job=$items | Where-Object kind -eq 'CronJob'
    $role=$items | Where-Object kind -eq 'Role'
    $goldEnv=$job.spec.jobTemplate.spec.template.spec.containers[0].env
    if ($job.spec.suspend -or ($role.rules[0].resourceNames -join ',') -ne 'inhousesystems-daily-processing' -or
        ($goldEnv | Where-Object name -eq 'RWS_DAILY_DISPATCH').value -ne 'true' -or
        ($goldEnv | Where-Object name -eq 'CDB_DAILY_DISPATCH').value -ne 'false') {throw 'Incorrect RWS-only rollout.'}
    & (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath -Component Gold -DispatchRws -DispatchCdb | Out-Null
    $items=(Get-Content -Raw $outputPath | ConvertFrom-Json).items
    $role=$items | Where-Object kind -eq 'Role'
    if (($role.rules[0].resourceNames -join ',') -ne 'inhousesystems-daily-processing,cdb-daily-processing') {throw 'Incorrect Gold dispatch upgrade.'}
    & (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath -Component Gold -DispatchCdb -DispatchPdpa | Out-Null
    $items=(Get-Content -Raw $outputPath | ConvertFrom-Json).items
    $one=@($items | Where-Object kind -eq 'CronJob')
    $role=$items | Where-Object kind -eq 'Role'
    $pod=$one[0].spec.jobTemplate.spec.template.spec
    if ($one.Count -ne 1 -or -not $one[0].spec.suspend -or
        ($role.rules[0].resourceNames -join ',') -ne 'cdb-daily-processing,pdpa-daily-processing' -or
        ($pod.containers[0].env | Where-Object name -eq 'PDPA_DAILY_DISPATCH').value -ne 'true' -or
        -not ($pod.volumes | Where-Object name -eq 'job-dispatch')) {throw 'Incorrect Gold-managed CDB-to-PDPA rollout.'}
    foreach ($component in @('Gold','Cdb')) {
        $refused=$false
        try {& (Join-Path $package 'Render.ps1') -SettingsPath $settingsPath -OutputPath $outputPath -Component $component -DispatchPdpa | Out-Null}
        catch {$refused=$true}
        if (-not $refused) {throw 'PDPA must be enabled on Gold together with CDB.'}
    }
    Write-Output 'PASS: four independent packages, Gold-managed PDPA wait, credential isolation and no CDB dispatch grants.'
} finally {
    $resolved=[IO.Path]::GetFullPath($fixture)
    $root=[IO.Path]::GetFullPath($ScratchRoot).TrimEnd([char[]]@('\','/'))+[IO.Path]::DirectorySeparatorChar
    if ($resolved.StartsWith($root,[StringComparison]::OrdinalIgnoreCase) -and
        ([IO.Path]::GetFileName($resolved)).StartsWith('gold-rws-render-')) {Remove-Item -LiteralPath $resolved -Recurse -Force}
}
