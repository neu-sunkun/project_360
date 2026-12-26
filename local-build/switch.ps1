[CmdletBinding()]
param([switch]$Rollback)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$oldRoot = Split-Path -Parent (Split-Path -Parent $root)
$gateway = Join-Path $root 'workbench_gateway_api'
$oldGateway = Join-Path $oldRoot 'workbench_backend'
$private = Join-Path $root '.local/project360'
$compose = Join-Path $private 'compose.json'
$marker = Join-Path $private 'cutover-completed'
$stateCopied = Join-Path $private 'scheduler-state-copied'
$baseline = Get-Content -LiteralPath (Join-Path $private 'original-containers.json') -Raw | ConvertFrom-Json -AsHashtable
$taskNames = [ordered]@{ gold = 'Workbench Gold Refresh (Local)'; monitor = 'Workbench Daily Processing Monitor (Local)' }

function Invoke-LocalDocker([string[]]$Arguments) {
    & docker @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Docker failed during $($Arguments[0])." }
}

function RequireIdleProcessing {
    if ((Get-ScheduledTask -TaskName $taskNames.gold).State -eq 'Running') {
        throw 'Gold refresh is currently running. Wait for it to finish before switching.'
    }
    foreach ($folder in @($oldGateway, $gateway)) {
        if (Get-ChildItem -LiteralPath (Join-Path $folder '.local/daily-processing/requests') -File -ErrorAction SilentlyContinue) {
            throw 'A manual or recovery job is pending. Wait for it to finish before switching.'
        }
    }
}

function PauseProcessing {
    foreach ($name in $taskNames.Values) { Disable-ScheduledTask -TaskName $name | Out-Null }
    Stop-ScheduledTask -TaskName $taskNames.monitor
}

function ResumeProcessing([string]$Target) {
    foreach ($key in $taskNames.Keys) {
        [xml]$original = Get-Content -LiteralPath (Join-Path $private "$key-task.xml") -Raw
        $exec = $original.Task.Actions.Exec
        $arguments = $exec.Arguments
        $directory = $exec.WorkingDirectory
        if ($Target -eq $gateway) {
            if (!$arguments.Contains($oldGateway)) { throw "The previous $key job does not use the expected checkout." }
            $arguments = $arguments.Replace($oldGateway, $gateway)
            $directory = $gateway
        }
        $action = if ($key -eq 'monitor' -and $Target -eq $gateway) {
            & (Join-Path $gateway 'scripts/Register-DailyProcessingMonitor.ps1') -ActionOnly
        } else {
            New-ScheduledTaskAction -Execute $exec.Command -Argument $arguments -WorkingDirectory $directory
        }
        Set-ScheduledTask -TaskName $taskNames[$key] -Action $action | Out-Null
        Enable-ScheduledTask -TaskName $taskNames[$key] | Out-Null
    }
    Start-ScheduledTask -TaskName $taskNames.monitor
}

function CopyProcessingState([string]$Source, [string]$Destination, [switch]$Restore) {
    foreach ($relative in @('.local/gold-refresh-logs', '.local/daily-processing/status')) {
        $from = Join-Path $Source $relative
        $to = Join-Path $Destination $relative
        if (!(Test-Path -LiteralPath $from)) { continue }
        New-Item -ItemType Directory -Path $to -Force | Out-Null
        foreach ($item in Get-ChildItem -LiteralPath $from -Force) {
            if ($item.Name -eq 'refresh-chain.lock') { continue }
            Copy-Item -LiteralPath $item.FullName -Destination $to -Recurse -Force
        }
    }
    if ($Restore) {
        $relative = '.local/gold-refresh-logs/rws-pending.json'
        $oldPending = Join-Path $Destination $relative
        if ((Test-Path -LiteralPath $oldPending) -and !(Test-Path -LiteralPath (Join-Path $Source $relative))) {
            Move-Item -LiteralPath $oldPending -Destination (Join-Path $private ('archived-pending-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfff') + '.json'))
        }
    }
}

function LocalHttp([string]$Url) {
    $response = Invoke-WebRequest -Uri $Url -TimeoutSec 5 -SkipHttpErrorCheck
    if ($response.StatusCode -ne 200) { throw "HTTP $($response.StatusCode) at $Url" }
    return $response
}

function VerifyApplication {
    $urls = @(
        'http://127.0.0.1:5173/', 'http://127.0.0.1:4000/health',
        'http://127.0.0.1:8083/health', 'http://127.0.0.1:5173/ui/admin/manifest.json',
        'http://127.0.0.1:5173/ui/cdb/manifest.json', 'http://127.0.0.1:5173/ui/cases/manifest.json'
    ) + @(4011..4015 | ForEach-Object { "http://127.0.0.1:$_/ready" }) +
        @(5174..5179 | ForEach-Object { "http://127.0.0.1:$_/manifest.json" })
    foreach ($url in $urls) { LocalHttp $url | Out-Null }
    Write-Output "Passed $($urls.Count) local frontend, gateway, manifest and database readiness checks."
}

function RestoreOriginal {
    PauseProcessing
    Invoke-LocalDocker @('compose','-f',$compose,'stop','--timeout','15')
    $originalFirst = @($baseline.Keys | Where-Object { $_ -ne 'mastersearch-service' } | ForEach-Object { $baseline[$_].id })
    Invoke-LocalDocker (@('start') + $originalFirst) | Out-Null
    $clientReady = $false
    for ($attempt = 0; $attempt -lt 30; $attempt++) {
        $code = & curl.exe --silent --max-time 3 --output NUL --write-out '%{http_code}' http://127.0.0.1:4011/ready
        if ($code -eq '200') { $clientReady = $true; break }
        Start-Sleep -Seconds 2
    }
    if ($clientReady) {
        Invoke-LocalDocker @('start', $baseline['mastersearch-service'].id) | Out-Null
    } else {
        Write-Warning 'Original Client 360 has not become ready. Original Master Search still needs its upstream.'
    }
    if (Test-Path -LiteralPath $stateCopied) {
        CopyProcessingState $gateway $oldGateway -Restore
    }
    ResumeProcessing $oldGateway
    if (Test-Path -LiteralPath $marker) {
        Move-Item -LiteralPath $marker -Destination (Join-Path $private ('rolled-back-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfff')))
    }
    Write-Output 'Original containers and scheduler actions restored.'
}

if ($Rollback) {
    RequireIdleProcessing
    RestoreOriginal
    return
}
if (Test-Path -LiteralPath $marker) { throw 'project_360 is already active.' }
RequireIdleProcessing
foreach ($service in $baseline.Keys) {
    $old = & docker inspect -f '{{.State.Running}}' $baseline[$service].id
    if ($LASTEXITCODE -ne 0 -or $old -ne 'true') { throw "The original $service changed since preparation." }
    & docker image inspect "project360-local/${service}:cutover" --format '{{.Id}}' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Missing new image for $service." }
}
Invoke-LocalDocker @('compose','-f',$compose,'create','--no-build','--force-recreate')
RequireIdleProcessing
try {
    PauseProcessing
    CopyProcessingState $oldGateway $gateway
    Set-Content -LiteralPath $stateCopied -Value ([DateTime]::UtcNow.ToString('o'))
    Invoke-LocalDocker (@('stop','--timeout','20') + @($baseline.Values | ForEach-Object { $_.id })) | Out-Null
    Invoke-LocalDocker @('compose','-f',$compose,'up','-d','--no-build','--no-recreate','--wait','--wait-timeout','90','client360-service')
    Invoke-LocalDocker @('compose','-f',$compose,'up','-d','--no-build','--no-recreate','--wait','--wait-timeout','180')
    VerifyApplication
    $resumeAt = [DateTime]::UtcNow
    ResumeProcessing $gateway
    $snapshot = Join-Path $gateway '.local/daily-processing/status/snapshot.json'
    for ($attempt = 0; $attempt -lt 20; $attempt++) {
        $info = Get-Item -LiteralPath $snapshot -ErrorAction SilentlyContinue
        if ($info -and $info.LastWriteTimeUtc -ge $resumeAt) { break }
        Start-Sleep -Seconds 2
    }
    if (!$info -or $info.LastWriteTimeUtc -lt $resumeAt) { throw 'The new Daily Processing monitor did not publish a fresh snapshot.' }
    Set-Content -LiteralPath $marker -Value ([DateTime]::UtcNow.ToString('o'))
    Write-Output 'project_360 is active on the original local ports. The Daily Processing monitor is publishing.'
} catch {
    Write-Warning "Cutover checks failed. $($_.Exception.Message)"
    RestoreOriginal
    throw 'The cutover was rolled back.'
}
