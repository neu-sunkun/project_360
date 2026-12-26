[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [string]$TaskName = 'Workbench Gold Refresh (Local)',
    [string]$UserId = [Security.Principal.WindowsIdentity]::GetCurrent().Name
)
$ErrorActionPreference = 'Stop'
if ((Get-TimeZone).Id -ne 'Singapore Standard Time') {
    throw 'This local task requires the Windows time zone Singapore Standard Time. No system time-zone change was made.'
}
$existing = Get-ScheduledTask -TaskName $TaskName -TaskPath '\' -ErrorAction SilentlyContinue
if ($existing) { throw "Task '$TaskName' already exists. Inspect it before explicitly updating or replacing it." }
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$node = (Get-Command node.exe -ErrorAction Stop).Source
$entry = Join-Path $PSScriptRoot 'Invoke-LocalGoldRefresh.ps1'
$shell = Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
if (-not (Test-Path (Join-Path $root '.env.gold-refresh.local'))) { throw 'Local operator configuration is missing.' }
$arguments = '-NoProfile -NonInteractive -WindowStyle Hidden -ExecutionPolicy Bypass -File "{0}" -NodePath "{1}"' -f $entry, $node
$action = New-ScheduledTaskAction -Execute $shell -Argument $arguments -WorkingDirectory $root
# Begin tomorrow: registering a schedule must not trigger a missed run today.
$trigger = New-ScheduledTaskTrigger -Weekly -WeeksInterval 1 -DaysOfWeek Monday,Tuesday,Wednesday,Thursday,Friday -At ([DateTime]::Today.AddDays(1).AddHours(10))
$principal = New-ScheduledTaskPrincipal -UserId $UserId -LogonType Interactive -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -WakeToRun -MultipleInstances IgnoreNew `
    -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 15) `
    -ExecutionTimeLimit (New-TimeSpan -Minutes 165) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
$description = 'Local gold from Redshift, then one RWS PostgreSQL call, 10:00 Singapore Monday-Friday. Requires signed-in user, Docker and local databases. Logs: .local/gold-refresh-logs. Does not target RDS.'
if ($PSCmdlet.ShouldProcess($TaskName, 'Register enabled weekday local gold refresh task (first eligible run tomorrow)')) {
    Register-ScheduledTask -TaskName $TaskName -TaskPath '\' -Action $action -Trigger $trigger `
        -Principal $principal -Settings $settings -Description $description | Out-Null
    Get-ScheduledTask -TaskName $TaskName -TaskPath '\' | Select-Object TaskName, State
    Get-ScheduledTaskInfo -TaskName $TaskName -TaskPath '\' | Select-Object NextRunTime, LastTaskResult
}
