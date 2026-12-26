#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$DatabaseContainer,
    [Parameter(Mandatory)][string]$Database,
    [Parameter(Mandatory)][string]$DatabaseOwner
)
$ErrorActionPreference = 'Stop'
if ($DatabaseContainer -notmatch '^[A-Za-z0-9][A-Za-z0-9_.-]*$' -or
    $Database -notmatch '^[A-Za-z_][A-Za-z0-9_]*$' -or $DatabaseOwner -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') {
    throw 'Explicit existing database container, database and owner identifiers are required.'
}
# There are deliberately no legacy defaults, URL rewrites, login creation or password operations.
$migration = Join-Path $PSScriptRoot '../src/main/resources/db/V3__inbox_revisions.sql'
$start = [Diagnostics.ProcessStartInfo]::new('docker')
$start.UseShellExecute = $false
$start.CreateNoWindow = $true
$start.RedirectStandardInput = $true
$start.RedirectStandardOutput = $true
$start.RedirectStandardError = $true
foreach ($argument in @('exec','-i',$DatabaseContainer,'psql','-X','-q','-1','-v','ON_ERROR_STOP=1',
                        '-U',$DatabaseOwner,'-d',$Database,'-f','-')) { $start.ArgumentList.Add($argument) }
$process = [Diagnostics.Process]::Start($start)
try {
    $process.StandardInput.Write([IO.File]::ReadAllText($migration))
    $process.StandardInput.Close()
    $null = $process.StandardOutput.ReadToEnd()
    $null = $process.StandardError.ReadToEnd()
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { throw 'Inbox revision migration failed; the transaction was rolled back. Check the existing database target and owner privileges.' }
} finally { $process.Dispose() }
Write-Output 'Inbox revision migration applied to the explicitly selected existing source; database connection and credentials unchanged.'
