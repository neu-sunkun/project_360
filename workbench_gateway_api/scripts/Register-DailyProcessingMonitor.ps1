[CmdletBinding()]
param([switch]$ActionOnly)

$ErrorActionPreference = 'Stop'
$name = 'Workbench Daily Processing Monitor (Local)'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$node = (Get-Command node.exe -ErrorAction Stop).Source
$runner = Join-Path $root 'tools/data-import/daily-processing-monitor.js'
$launcher = Join-Path $PSScriptRoot 'Start-DailyProcessingMonitor.js'
$shell = Join-Path $env:SystemRoot 'System32/wscript.exe'
$arguments = '//B //Nologo //E:JScript "{0}" "{1}" "{2}"' -f $launcher, $node, $runner
$action = New-ScheduledTaskAction -Execute $shell -Argument $arguments -WorkingDirectory $root
if ($ActionOnly) { return $action }
$user = [Security.Principal.WindowsIdentity]::GetCurrent().Name
$dir = Join-Path $root '.local/daily-processing'
New-Item -ItemType Directory -Force -Path (Join-Path $dir 'status'),(Join-Path $dir 'requests') | Out-Null
$triggers = @(
    (New-ScheduledTaskTrigger -AtLogOn -User $user),
    (New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 1))
)
$principal = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Seconds 0) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable
if (Get-ScheduledTask -TaskName $name -TaskPath '\' -ErrorAction SilentlyContinue) {
    throw 'The monitor task already exists. Stop and update the monitor task explicitly if its registration changes.'
}
Register-ScheduledTask -TaskName $name -TaskPath '\' -Action $action -Trigger $triggers -Principal $principal -Settings $settings -Description 'Read-only Daily Processing monitor with four fixed manual job requests. No automatic database refresh.' | Out-Null
Start-ScheduledTask -TaskName $name -TaskPath '\'
