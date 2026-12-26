[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$KubeconfigPath,
    [string]$FixtureImage = 'node:26.13.0-alpine'
)
$ErrorActionPreference = 'Stop'
$kubeconfig = (Resolve-Path -LiteralPath $KubeconfigPath).Path
$context = 'kind-gold-wait-rehearsal'
$cluster = kubectl --kubeconfig $kubeconfig --context $context config view --minify -o json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $cluster.clusters.Count -ne 1 -or $cluster.clusters[0].name -ne $context -or
    $cluster.clusters[0].cluster.server -notmatch '^https://127\.0\.0\.1:\d+$') {
    throw 'Use the separate kubeconfig from the local kind cluster named gold-wait-rehearsal.'
}
$namespace = 'gold-wait-test-' + [guid]::NewGuid().ToString('N').Substring(0, 10)
$scope = @('--kubeconfig', $kubeconfig, '--context', $context, '-n', $namespace)

function Invoke-Kube {
    $result = kubectl @scope @args
    if ($LASTEXITCODE -ne 0) { throw "Fixture kubectl command failed: $($args -join ' ')" }
    $result
}

function Apply-Fixture($manifest) {
    $manifest | ConvertTo-Json -Depth 20 -Compress | kubectl @scope create -f - | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Could not create fixture $($manifest.metadata.name)." }
}

function New-FixtureSpec([string]$Command) {
    return @{backoffLimit=0; template=@{spec=@{restartPolicy='Never'; containers=@(
        @{name='fixture'; image=$FixtureImage; imagePullPolicy='Never'; command=@('sh','-ec',$Command)}
    )}}}
}

function New-GoldFixture([string]$Name,[string]$Command) {
    Apply-Fixture @{apiVersion='batch/v1';kind='Job';metadata=@{name=$Name};spec=(New-FixtureSpec $Command)}
}

function Get-FixtureChildren([string]$GoldJob) {
    $result = Invoke-Kube get jobs -l "batch.workbench/gold-job=$GoldJob" -o json | ConvertFrom-Json
    $result.items
}

function Wait-ThenStartChildren([string]$GoldJob,[string]$Timeout) {
    # The return code gates all writes. A timed-out or failed wait leaves children uncreated.
    $waitResult = kubectl @scope wait --for=condition=complete "job/$GoldJob" "--timeout=$Timeout" 2>&1
    if ($LASTEXITCODE -ne 0) { return $false }
    Write-Host $waitResult
    # Fixture checkpoint represents the values a real orchestrator reads after Gold commits.
    $expected = [ordered]@{
        EXPECTED_GOLD_JOB_NAMESPACE=$namespace
        EXPECTED_GOLD_JOB_NAME=$GoldJob
        EXPECTED_GOLD_SOURCE_COMPLETED_AT='2026-12-08 02:00:00.123456+00'
        EXPECTED_GOLD_PUBLICATION_DATE='2026-12-08'
    }
    foreach ($stage in @('rws','cdb')) {
        $child = "$stage-$GoldJob"
        $existingJson = Invoke-Kube get job $child --ignore-not-found -o json
        if ($existingJson) {
            $existing = $existingJson | ConvertFrom-Json
            if ($existing.metadata.labels.'batch.workbench/gold-job' -ne $GoldJob) {
                throw "Child Job name belongs to a different Gold Job: $child"
            }
        } else {
            $job = Invoke-Kube create job $child "--from=cronjob/$stage-template" --dry-run=client -o json | ConvertFrom-Json
            $job.metadata | Add-Member -NotePropertyName labels -NotePropertyValue @{'batch.workbench/gold-job'=$GoldJob} -Force
            $envEntries = @($expected.GetEnumerator() | ForEach-Object { @{name=$_.Key;value=$_.Value} })
            $job.spec.template.spec.containers[0] | Add-Member -NotePropertyName env -NotePropertyValue $envEntries -Force
            Apply-Fixture $job
        }
        $actual = Invoke-Kube get job $child -o json | ConvertFrom-Json
        $actualEnv = $actual.spec.template.spec.containers[0].env
        foreach ($key in $expected.Keys) {
            if (($actualEnv | Where-Object name -eq $key).value -cne $expected[$key]) {
                throw "Child Job $child did not receive the expected $key."
            }
        }
    }
    return $true
}

Invoke-Kube create namespace $namespace | Out-Null
try {
    $verifyPublication = 'test -n "$EXPECTED_GOLD_JOB_NAMESPACE"; test "$EXPECTED_GOLD_JOB_NAME" = gold-success; test "$EXPECTED_GOLD_SOURCE_COMPLETED_AT" = "2026-12-08 02:00:00.123456+00"; test "$EXPECTED_GOLD_PUBLICATION_DATE" = "2026-12-08"'
    foreach ($stage in @('rws','cdb')) {
        Apply-Fixture @{apiVersion='batch/v1';kind='CronJob';metadata=@{name="$stage-template"};
            spec=@{schedule='0 10 * * 1-5';timeZone='Asia/Singapore';suspend=$true;jobTemplate=@{spec=(New-FixtureSpec $verifyPublication)}}}
    }

    New-GoldFixture 'gold-success' 'sleep 8'
    if (@(Get-FixtureChildren 'gold-success').Count) { throw 'Children existed before the successful wait.' }
    if (-not (Wait-ThenStartChildren 'gold-success' '90s')) { throw 'The successful Gold fixture did not complete.' }
    Invoke-Kube wait --for=condition=complete job/rws-gold-success job/cdb-gold-success --timeout=90s
    if (-not (Wait-ThenStartChildren 'gold-success' '5s') -or @(Get-FixtureChildren 'gold-success').Count -ne 2) {
        throw 'Re-running the wait created an unexpected number of children.'
    }
    Write-Output 'PASS: both children received the exact fixture publication after Gold completed. Retrying reused the same Jobs.'

    New-GoldFixture 'gold-failed' 'exit 17'
    Invoke-Kube wait --for=condition=failed job/gold-failed --timeout=90s
    if ((Wait-ThenStartChildren 'gold-failed' '3s') -or @(Get-FixtureChildren 'gold-failed').Count) {
        throw 'A failed Gold Job started a child.'
    }
    Write-Output 'PASS: failed Gold left both children uncreated.'

    New-GoldFixture 'gold-slow' 'sleep 30'
    if ((Wait-ThenStartChildren 'gold-slow' '2s') -or @(Get-FixtureChildren 'gold-slow').Count) {
        throw 'A timed-out Gold wait started a child.'
    }
    Write-Output 'PASS: a timed-out Gold wait left both children uncreated.'
} finally {
    Invoke-Kube delete namespace $namespace --wait=false | Out-Null
}
