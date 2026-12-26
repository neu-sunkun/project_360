[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$SettingsPath,
    [Parameter(Mandatory = $true)][string]$OutputPath,
    [ValidateSet('All','Gold','Rws','Cdb','Pdpa')][string]$Component = 'All',
    [switch]$DispatchRws,
    [switch]$DispatchCdb,
    [switch]$DispatchPdpa,
    [switch]$EnableGoldSchedule
)
$ErrorActionPreference='Stop'
$settings=Get-Content -LiteralPath $SettingsPath -Raw | ConvertFrom-Json
$rolePrefix=[string]$settings.rolePrefix
if ($rolePrefix -cnotmatch '^((dev|uat|prod)_)?$') {throw 'Invalid database rolePrefix'}
$definitions=[ordered]@{
    Gold=@{template='cronjob.template.json';name='gold-daily-refresh';account='goldServiceAccountName';secret='credentialsSecret'}
    Rws=@{template='inhousesystems.cronjob.template.json';name='inhousesystems-daily-processing';account='inhousesystemsServiceAccountName';secret='rwsCredentialsSecret';url='RWS_PROCESSING_DATABASE_URL'}
    Cdb=@{template='cdb.cronjob.template.json';name='cdb-daily-processing';account='cdbServiceAccountName';secret='cdbCredentialsSecret';url='CDB_PROCESSING_DATABASE_URL'}
    Pdpa=@{template='pdpa.cronjob.template.json';name='pdpa-daily-processing';account='pdpaServiceAccountName';secret='pdpaCredentialsSecret';url='PDPA_PROCESSING_DATABASE_URL'}
}

if ($Component -eq 'All') {
    if ($DispatchRws -or $DispatchCdb -or $DispatchPdpa) { throw 'Use dispatch switches with an individual parent package.' }
    $selected=@('Gold','Rws')
    if ($settings.cdbCredentialsSecret -or $settings.cdbServiceAccountName) { $selected+='Cdb' }
    if ($settings.pdpaCredentialsSecret -or $settings.pdpaServiceAccountName) {
        if ('Cdb' -notin $selected) { throw 'PDPA requires the CDB package.' }
        $selected+='Pdpa'
    }
    $sendRws=$true
    $sendCdb='Cdb' -in $selected
    $sendPdpa='Pdpa' -in $selected
} else {
    if (($DispatchRws -or $DispatchCdb -or $DispatchPdpa -or $EnableGoldSchedule) -and $Component -ne 'Gold') {
        throw 'The Gold dispatch and schedule switches apply only to Gold.'
    }
    if ($DispatchPdpa -and -not $DispatchCdb) { throw 'PDPA requires Gold to wait for CDB.' }
    $selected=@($Component)
    $sendRws=$DispatchRws.IsPresent
    $sendCdb=$DispatchCdb.IsPresent
    $sendPdpa=$DispatchPdpa.IsPresent
}
$includeCdbOutbound='Cdb' -in $selected -and [bool]($settings.cdbS3Bucket -or $settings.cdbS3Region -or $settings.cdbS3RoleArn)
$coordinateGold='Gold' -in $selected -and ($sendRws -or $sendCdb)
$accountFields=@($selected | ForEach-Object { $definitions[$_].account })
$secretFields=@($selected | ForEach-Object { $definitions[$_].secret })
if ($coordinateGold) { $accountFields+='goldCoordinatorServiceAccountName' }
if ($coordinateGold -or $selected -contains 'Rws' -or $selected -contains 'Pdpa') { $secretFields+='publicationReaderSecret' }
if ($selected -contains 'Cdb') { $secretFields+='cdbPublicationReaderSecret' }
$names=@('namespace','caConfigMap')+$accountFields+$secretFields
foreach ($name in @('image')+$names) {
    $value=[string]$settings.$name
    if ([string]::IsNullOrWhiteSpace($value) -or $value -match 'REPLACE|[<>\r\n]') { throw "Set '$name' before rendering." }
}
foreach ($name in $names) {
    if ($settings.$name.Length -gt 63 -or $settings.$name -cnotmatch '^[a-z0-9]([-a-z0-9]*[a-z0-9])?$') { throw "Invalid Kubernetes name: $name" }
}
if ($settings.image -notmatch '(@sha256:[a-f0-9]{64}|:[^/:@\s]+)$' -or $settings.image -match ':latest$|\s') { throw 'Use a versioned image or digest.' }

# Prevent accidental reuse in the combined settings and in a component rendered from them.
foreach ($fields in @(@('credentialsSecret','publicationReaderSecret','cdbPublicationReaderSecret','rwsCredentialsSecret','cdbCredentialsSecret','pdpaCredentialsSecret'),
    @('goldServiceAccountName','goldCoordinatorServiceAccountName','inhousesystemsServiceAccountName','cdbServiceAccountName','pdpaServiceAccountName'))) {
    $configured=@($fields | ForEach-Object { $settings.$_ } | Where-Object { $_ -and $_ -notmatch '^REPLACE' })
    if (@($configured | Select-Object -Unique).Count -ne $configured.Count) { throw 'Use dedicated credential Secrets and ServiceAccounts per component.' }
}
if ('default' -in @($accountFields | ForEach-Object { $settings.$_ })) { throw 'Use a dedicated ServiceAccount.' }
foreach ($name in @('runAsUser','runAsGroup')) {
    $id=0L
    if (-not [long]::TryParse([string]$settings.$name,[ref]$id) -or $id -lt 1) { throw "Use a non-root ID: $name" }
}
$port=0
if ('Gold' -in $selected -and (-not [int]::TryParse([string]$settings.redshiftPort,[ref]$port) -or $port -lt 1 -or $port -gt 65535)) {
    throw 'Invalid redshiftPort.'
}
function Assert-S3Settings([string]$Prefix) {
    if ([string]$settings.("${Prefix}S3Bucket") -cnotmatch '^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$' -or
        [string]$settings.("${Prefix}S3Region") -cnotmatch '^[a-z]{2}(-[a-z0-9]+)+-[0-9]+$' -or
        [string]$settings.("${Prefix}S3RoleArn") -cnotmatch '^arn:aws:iam::[0-9]{12}:role/[A-Za-z0-9+=,.@_/-]+$') {
        throw "Set the $Prefix S3 bucket, region and dedicated IRSA role ARN."
    }
}
if ('Rws' -in $selected) { Assert-S3Settings 'rws' }
if ($includeCdbOutbound) {
    Assert-S3Settings 'cdb'
    if ($settings.cdbS3RoleArn -eq $settings.rwsS3RoleArn) { throw 'Use distinct IRSA roles for RWS and CDB.' }
}
function Secret-Env([string]$Name,[string]$Secret) {
    return @{name=$Name;valueFrom=@{secretKeyRef=@{name=$Secret;key=$Name;optional=$false}}}
}
function New-DispatchResources([string]$Name,[string]$Account,[string[]]$Templates,$Pod,$Container,[switch]$WaitForJob) {
    $rules=@()
    if ($Templates.Count) {
        $verbs=@('create','get')
        if ($WaitForJob) { $verbs+=@('list','watch') }
        $rules+=@(
            @{apiGroups=@('batch');resources=@('cronjobs');resourceNames=$Templates;verbs=@('get')},
            @{apiGroups=@('batch');resources=@('jobs');verbs=$verbs}
        )
        $Pod.volumes+=@{name='job-dispatch';projected=@{defaultMode=292;sources=@(
            @{serviceAccountToken=@{path='token';expirationSeconds=3600}},
            @{configMap=@{name='kube-root-ca.crt';items=@(@{key='ca.crt';path='ca.crt'})}}
        )}}
        $Container.volumeMounts+=@{name='job-dispatch';mountPath='/var/run/secrets/job-dispatch';readOnly=$true}
    }
    # Keep the Role names stable so reapplying with no children also removes old API grants.
    return @(
        @{apiVersion='rbac.authorization.k8s.io/v1';kind='Role';metadata=@{name=$Name;namespace=$namespace};rules=$rules},
        @{apiVersion='rbac.authorization.k8s.io/v1';kind='RoleBinding';metadata=@{name=$Name;namespace=$namespace};
          roleRef=@{apiGroup='rbac.authorization.k8s.io';kind='Role';name=$Name};
          subjects=@(@{kind='ServiceAccount';name=$Account;namespace=$namespace})}
    )
}

$namespace=$settings.namespace
$items=@()
foreach ($stage in $selected) {
    $definition=$definitions[$stage]
    $job=Get-Content -LiteralPath (Join-Path $PSScriptRoot $definition.template) -Raw | ConvertFrom-Json
    $job.metadata | Add-Member -NotePropertyName namespace -NotePropertyValue $namespace
    $pod=$job.spec.jobTemplate.spec.template.spec
    $container=$pod.containers[0]
    $account=$settings.($definition.account)
    $serviceAccount=@{apiVersion='v1';kind='ServiceAccount';metadata=@{name=$account;namespace=$namespace};automountServiceAccountToken=$false}
    $pod | Add-Member -NotePropertyName serviceAccountName -NotePropertyValue $account
    $pod.securityContext | Add-Member -NotePropertyName runAsUser -NotePropertyValue ([long]$settings.runAsUser)
    $pod.securityContext | Add-Member -NotePropertyName runAsGroup -NotePropertyValue ([long]$settings.runAsGroup)
    if ($settings.imagePullSecrets.Count -gt 0) {
        $refs=@($settings.imagePullSecrets | ForEach-Object {
            if ($_ -cnotmatch '^[a-z0-9]([-a-z0-9.]*[a-z0-9])?$') { throw 'Invalid image pull Secret.' }
            @{name=$_}
        })
        $pod | Add-Member -NotePropertyName imagePullSecrets -NotePropertyValue $refs
    }
    if ($settings.podLabels) {
        foreach ($label in $settings.podLabels.PSObject.Properties) {
            if ($label.Name -in @('app.kubernetes.io/name','app.kubernetes.io/component','batch.kubernetes.io/job-name','batch.kubernetes.io/controller-uid','job-name','controller-uid')) { throw 'Keep built-in workload identity labels.' }
            $job.spec.jobTemplate.spec.template.metadata.labels | Add-Member -NotePropertyName $label.Name -NotePropertyValue ([string]$label.Value)
        }
    }
    $container.env+=@{name='DATABASE_ROLE_PREFIX';value=$rolePrefix}
    $container | Add-Member -NotePropertyName image -NotePropertyValue $settings.image
    $container | Add-Member -NotePropertyName workingDir -NotePropertyValue '/opt/workbench/tools/data-import'
    $pod.volumes+=@{name='database-ca';configMap=@{name=$settings.caConfigMap;optional=$false;items=@(@{key='ca-bundle.pem';path='ca-bundle.pem'})}}
    if ($stage -eq 'Gold') {
        $job.spec.suspend=-not $EnableGoldSchedule
        $container.env+=@{name='REDSHIFT_PORT';value=[string]$port}
        foreach ($key in @('CLIENT_DATA_ADMIN_URL','REDSHIFT_HOST','REDSHIFT_DATABASE','REDSHIFT_USERNAME','REDSHIFT_PASSWORD')) {
            $container.env+=(Secret-Env $key $settings.credentialsSecret)
        }
        $templates=@()
        if ($sendRws) { $templates+=$definitions.Rws.name }
        if ($sendCdb) { $templates+=$definitions.Cdb.name }
        if ($sendPdpa) { $templates+=$definitions.Pdpa.name }
        if ($coordinateGold) {
            $coordinator=$settings.goldCoordinatorServiceAccountName
            $workerSpec=$job.spec.jobTemplate.spec | ConvertTo-Json -Depth 60 -Compress | ConvertFrom-Json
            $workerSpec.activeDeadlineSeconds=9900
            if ($sendPdpa) { $job.spec.jobTemplate.spec.activeDeadlineSeconds=18000 }
            $items+=@(
                @{apiVersion='v1';kind='ConfigMap';metadata=@{name='gold-refresh-worker';namespace=$namespace};
                    data=@{'spec.json'=($workerSpec | ConvertTo-Json -Depth 60 -Compress)}},
                @{apiVersion='v1';kind='ServiceAccount';metadata=@{name=$coordinator;namespace=$namespace};automountServiceAccountToken=$false}
            )
            $pod.serviceAccountName=$coordinator
            $container.name='coordinator'
            $container.args[1]='coordinate'
            $container.resources.requests.cpu='100m'
            $container.resources.requests.memory='128Mi'
            $container.resources.limits.cpu='500m'
            $container.resources.limits.memory='256Mi'
            $container.env=@($container.env | Where-Object name -in @('TZ','DATABASE_ROLE_PREFIX','RDS_CA_FILE','GOLD_REFRESH_JOB_NAMESPACE','GOLD_REFRESH_JOB_NAME'))
            $container.env+=@(
                (Secret-Env 'GOLD_PUBLICATION_DATABASE_URL' $settings.publicationReaderSecret),
                @{name='RWS_DAILY_DISPATCH';value=$sendRws.ToString().ToLowerInvariant()},
                @{name='CDB_DAILY_DISPATCH';value=$sendCdb.ToString().ToLowerInvariant()},
                @{name='PDPA_DAILY_DISPATCH';value=$sendPdpa.ToString().ToLowerInvariant()}
            )
            $pod.volumes+=@{name='gold-worker-spec';configMap=@{name='gold-refresh-worker';optional=$false}}
            $container.volumeMounts+=@{name='gold-worker-spec';mountPath='/etc/gold-worker';readOnly=$true}
            $items+=@(New-DispatchResources 'gold-dispatch-inhousesystems' $coordinator $templates $pod $container -WaitForJob)
        } else {
            $items+=@(New-DispatchResources 'gold-dispatch-inhousesystems' $account $templates $pod $container)
        }
    } else {
        $reader=if ($stage -eq 'Cdb') { $settings.cdbPublicationReaderSecret } else { $settings.publicationReaderSecret }
        $container.env+=(Secret-Env 'GOLD_PUBLICATION_DATABASE_URL' $reader)
        $container.env+=(Secret-Env $definition.url $settings.($definition.secret))
    }
    if ($stage -eq 'Rws') {
        $serviceAccount.metadata.annotations=@{'eks.amazonaws.com/role-arn'=$settings.rwsS3RoleArn}
        $container.env+=@(
            @{name='RWS_S3_BUCKET';value=[string]$settings.rwsS3Bucket},
            @{name='RWS_S3_REGION';value=[string]$settings.rwsS3Region},
            @{name='RWS_S3_INBOUND_PREFIX';value='inbound/RWS'},
            @{name='RWS_S3_OUTBOUND_PREFIX';value='outbound/RWS'}
        )
    }
    if ($stage -eq 'Cdb') {
        # Clear grants from installations that used CDB-side PDPA dispatch.
        $items+=@(New-DispatchResources 'cdb-dispatch-pdpa' $account @() $pod $container)
        if ($includeCdbOutbound) {
            $serviceAccount.metadata.annotations=@{'eks.amazonaws.com/role-arn'=$settings.cdbS3RoleArn}
            $container.env+=@(
                @{name='CDB_S3_BUCKET';value=[string]$settings.cdbS3Bucket},
                @{name='CDB_S3_REGION';value=[string]$settings.cdbS3Region},
                @{name='CDB_S3_OUTBOUND_PREFIX';value='outbound/CDB'},
                @{name='AWS_EC2_METADATA_DISABLED';value='true'}
            )
            ($pod.volumes | Where-Object name -eq 'tmp').emptyDir.sizeLimit='256Mi'
        }
    }
    $items+=@($serviceAccount,$job)
}
$manifest=@{apiVersion='v1';kind='List';items=$items}
$outputFullPath=[IO.Path]::GetFullPath($OutputPath)
$inputs=@([IO.Path]::GetFullPath($SettingsPath))+@(Get-ChildItem -LiteralPath $PSScriptRoot -File |
    Where-Object {$_.Name -notlike '*.rendered.json' -and $_.Name -ne 'settings.local.json'} | ForEach-Object FullName)
if ($outputFullPath -in $inputs) { throw 'Output must not overwrite package sources or settings.' }
[IO.File]::WriteAllText($outputFullPath,($manifest | ConvertTo-Json -Depth 60)+[Environment]::NewLine,[Text.UTF8Encoding]::new($false))
Write-Output "Rendered $($selected -join ', ') to $outputFullPath. Keep downstream CronJobs suspended."
