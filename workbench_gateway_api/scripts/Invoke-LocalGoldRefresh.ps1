[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$NodePath,
    [switch]$CheckOnly,
    [ValidateSet('gold','rws','cdb','pdpa')][string]$Job = 'gold',
    [string]$RequestId
)
$ErrorActionPreference = 'Stop'

function Invoke-GoldImporter([string]$Executable, [switch]$ReadOnly) {
    $runner = Join-Path $PSScriptRoot '../tools/data-import/local-gold-refresh.js'
    if (-not (Test-Path -LiteralPath $Executable -PathType Leaf)) { throw 'Configured Node executable is missing.' }
    if ($ReadOnly) { & $Executable $runner --check | Out-Host }
    else { & $Executable $runner | Out-Host }
    return $LASTEXITCODE
}

function Invoke-RwsAfterGold([string]$Executable) {
    $shell = Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
    & $shell -NoProfile -NonInteractive -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'Invoke-LocalRwsProcessing.ps1') -NodePath $Executable | Out-Host
    return $LASTEXITCODE
}

function Invoke-DailyStage([string]$Executable, [string]$Logs, [string]$Stage, [switch]$Pdpa) {
    $runner = Join-Path $PSScriptRoot '../tools/data-import/local-cdb-daily.js'
    $stamp = [DateTime]::UtcNow.ToString('yyyy-MM-ddTHH-mm-ss-fffZ')
    $log = Join-Path $Logs "$($Stage.ToLowerInvariant())-$stamp-$PID.log"
    $arguments = '"{0}"' -f $runner
    if ($Pdpa) { $arguments += ' --pdpa' }
    try {
        $job = Start-Process -FilePath $Executable -ArgumentList $arguments -WindowStyle Hidden `
            -RedirectStandardOutput $log -RedirectStandardError "$log.stderr" -PassThru -Wait
    } catch {
        $cause = $_.Exception.GetBaseException()
        $failure = [ordered]@{
            timestamp = [DateTime]::UtcNow.ToString('o')
            stage = $Stage
            step = 'launch_runner'
            event = 'failed'
            reason = 'Windows could not start or monitor the configured Node runner.'
            errorType = $cause.GetType().Name
        }
        if ($cause -is [System.ComponentModel.Win32Exception]) { $failure.nativeErrorCode = $cause.NativeErrorCode }
        $failure | ConvertTo-Json -Compress | Add-Content -LiteralPath "$log.stderr" -Encoding UTF8
        Write-Output "$Stage runner failed to launch; log $log.stderr" | Out-Host
        return 1
    }
    if ($job.ExitCode -ne 0) {
        [ordered]@{
            timestamp = [DateTime]::UtcNow.ToString('o')
            stage = $Stage
            step = 'runner_process'
            event = 'exited'
            exitCode = $job.ExitCode
        } | ConvertTo-Json -Compress | Add-Content -LiteralPath "$log.stderr" -Encoding UTF8
    }
    Write-Output "$Stage completed with exit code $($job.ExitCode); log $log" | Out-Host
    return $job.ExitCode
}

function Invoke-CdbAfterGold([string]$Executable, [string]$Logs) {
    return (Invoke-DailyStage $Executable $Logs 'CDB')
}

function Invoke-PdpaAfterCdb([string]$Executable, [string]$Logs) {
    return (Invoke-DailyStage $Executable $Logs 'PDPA' -Pdpa)
}

function Invoke-CdbOutbound([string]$Executable, [string]$Logs, [string]$ProcessingDate) {
    if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot '../../.local/cdb-daily.env') -PathType Leaf)) {
        Write-Output 'CDB outbound is skipped because the local CDB job is unconfigured.' | Out-Host
        return 0
    }
    $runner = Join-Path $PSScriptRoot '../tools/data-import/local-cdb-outbound.js'
    $stamp = [DateTime]::UtcNow.ToString('yyyy-MM-ddTHH-mm-ss-fffZ')
    $log = Join-Path $Logs "cdb-outbound-$stamp-$PID.log"
    $job = Start-Process -FilePath $Executable -ArgumentList ('"{0}" {1}' -f $runner, $ProcessingDate) -WindowStyle Hidden `
        -RedirectStandardOutput $log -RedirectStandardError "$log.stderr" -PassThru -Wait
    Write-Output "CDB outbound completed with exit code $($job.ExitCode); log $log" | Out-Host
    return $job.ExitCode
}

function Save-PendingProcessing($State, [string]$Path) {
    $temporary = "$Path.$PID.tmp"
    $State | ConvertTo-Json | Set-Content -LiteralPath $temporary -Encoding UTF8
    Move-Item -LiteralPath $temporary -Destination $Path -Force
}

function Invoke-ProcessingStep([string]$Stage, [string]$Logs, [scriptblock]$Action, [string]$ManualId) {
    $directory = Join-Path $Logs 'activity'
    $runId = [guid]::NewGuid().ToString()
    $file = Join-Path $directory "$runId.json"
    $run = [PSCustomObject][ordered]@{
        id = $runId
        requestId = $ManualId
        recoveryOf = $env:RECOVERY_ORIGINAL_RUN
        job = $Stage
        startedAt = [DateTime]::UtcNow.ToString('o')
        finishedAt = $null
        status = 'running'
        exitCode = $null
    }
    try {
        New-Item -ItemType Directory -Path $directory -Force | Out-Null
        Save-PendingProcessing $run $file
    } catch { Write-Output 'Daily Processing could not record the start of this stage.' | Out-Host }
    try { $run.exitCode = & $Action } catch { $run.exitCode = 1 }
    finally {
        $run.finishedAt = [DateTime]::UtcNow.ToString('o')
        $run.status = if ($run.exitCode -eq 0) { 'succeeded' } else { 'failed' }
        try { Save-PendingProcessing $run $file }
        catch { Write-Output 'Daily Processing could not record the outcome of this stage.' | Out-Host }
    }
    return $run.exitCode
}

function Invoke-LocalGoldRefresh([string]$Executable, [switch]$ReadOnly,
    [string]$LogDirectory = (Join-Path $PSScriptRoot '../.local/gold-refresh-logs'),
    [string]$SelectedJob = 'gold', [string]$ManualId) {
    if ($ReadOnly) { return (Invoke-GoldImporter $Executable -ReadOnly) }
    $logs = [IO.Path]::GetFullPath($LogDirectory)
    New-Item -ItemType Directory -Path $logs -Force | Out-Null
    $pendingPath = Join-Path $logs 'rws-pending.json'
    # Serialize manual calls and task retries as well as the normal scheduled run.
    $chainLock = [IO.File]::Open((Join-Path $logs 'refresh-chain.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
    try {
        $today = [TimeZoneInfo]::ConvertTimeBySystemTimeZoneId([DateTime]::UtcNow, 'Singapore Standard Time').ToString('yyyy-MM-dd')
        if ($env:RECOVERY_MISSED_AT) {
            return (Invoke-ProcessingStep $SelectedJob $logs {
                switch ($SelectedJob) {
                    'gold' { Invoke-GoldImporter $Executable }
                    'rws' { Invoke-RwsAfterGold $Executable }
                    'cdb' { Invoke-CdbAfterGold $Executable $logs }
                    'pdpa' { Invoke-PdpaAfterCdb $Executable $logs }
                }
            } $ManualId)
        }
        if ($SelectedJob -ne 'gold') {
            return (Invoke-ProcessingStep $SelectedJob $logs {
                switch ($SelectedJob) {
                    'rws' { Invoke-RwsAfterGold $Executable }
                    'cdb' {
                        $result = Invoke-CdbAfterGold $Executable $logs
                        if ($result -eq 0) { $result = Invoke-CdbOutbound $Executable $logs $today }
                        $result
                    }
                    'pdpa' { Invoke-PdpaAfterCdb $Executable $logs }
                    default { 1 }
                }
            } $ManualId)
        }
        $pending = if (Test-Path -LiteralPath $pendingPath) { Get-Content -Raw -LiteralPath $pendingPath | ConvertFrom-Json } else { $null }
        if ($pending -and $pending.goldSucceededOn -eq $today) {
            Write-Output 'Gold already succeeded today; retrying unfinished processing.' | Out-Host
        } else {
            $goldExit = Invoke-ProcessingStep 'gold' $logs { Invoke-GoldImporter $Executable } $ManualId
            if ($goldExit -ne 0) { return $goldExit }
            $pending = [PSCustomObject]@{ goldSucceededOn = $today; recordedAt = [DateTime]::UtcNow.ToString('o') }
        }
        if (-not $pending.PSObject.Properties['rwsDone']) { $pending | Add-Member -NotePropertyName rwsDone -NotePropertyValue $false }
        if (-not $pending.PSObject.Properties['cdbDone']) { $pending | Add-Member -NotePropertyName cdbDone -NotePropertyValue $false }
        if (-not $pending.PSObject.Properties['cdbOutboundDone']) { $pending | Add-Member -NotePropertyName cdbOutboundDone -NotePropertyValue $false }
        if (-not $pending.PSObject.Properties['pdpaDone']) { $pending | Add-Member -NotePropertyName pdpaDone -NotePropertyValue $false }
        Save-PendingProcessing $pending $pendingPath
        $rwsExit = 0
        $cdbExit = 0
        $cdbOutboundExit = 0
        $pdpaExit = 0
        if (-not $pending.rwsDone) {
            try { $rwsExit = Invoke-ProcessingStep 'rws' $logs { Invoke-RwsAfterGold $Executable } $ManualId } catch { $rwsExit = 1 }
            $pending.rwsDone = $rwsExit -eq 0
            Save-PendingProcessing $pending $pendingPath
        }
        if (-not $pending.cdbDone) {
            try { $cdbExit = Invoke-ProcessingStep 'cdb' $logs { Invoke-CdbAfterGold $Executable $logs } $ManualId } catch { $cdbExit = 1 }
            $pending.cdbDone = $cdbExit -eq 0
            Save-PendingProcessing $pending $pendingPath
        }
        if ($pending.cdbDone -and -not $pending.pdpaDone) {
            try { $pdpaExit = Invoke-ProcessingStep 'pdpa' $logs { Invoke-PdpaAfterCdb $Executable $logs } $ManualId } catch { $pdpaExit = 1 }
            $pending.pdpaDone = $pdpaExit -eq 0
            Save-PendingProcessing $pending $pendingPath
        }
        if ($pending.cdbDone -and -not $pending.cdbOutboundDone) {
            try { $cdbOutboundExit = Invoke-ProcessingStep 'cdb' $logs { Invoke-CdbOutbound $Executable $logs $today } $ManualId } catch { $cdbOutboundExit = 1 }
            $pending.cdbOutboundDone = $cdbOutboundExit -eq 0
            Save-PendingProcessing $pending $pendingPath
        }
        if ($pending.rwsDone -and $pending.cdbDone -and $pending.pdpaDone -and $pending.cdbOutboundDone) {
            Remove-Item -LiteralPath $pendingPath
        }
        if ($cdbExit -ne 0) { return $cdbExit }
        if ($pdpaExit -ne 0) { return $pdpaExit }
        if ($cdbOutboundExit -ne 0) { return $cdbOutboundExit }
        return $rwsExit
    } finally { $chainLock.Dispose() }
}

# Dot sourcing exposes the orchestration functions for isolated failure tests.
if ($MyInvocation.InvocationName -ne '.') {
    try { exit (Invoke-LocalGoldRefresh $NodePath -ReadOnly:$CheckOnly -SelectedJob $Job -ManualId $RequestId) }
    catch {
        Write-Output 'Gold daily processing chain failed; check the refresh logs. Completed gold publication is retained.'
        exit 1
    }
}
