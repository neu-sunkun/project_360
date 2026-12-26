#requires -Version 7.0
[CmdletBinding()]
param([string]$DatabaseContainer='workbench_appshell-search-db-1')
$ErrorActionPreference='Stop'
if($DatabaseContainer -notmatch '^[A-Za-z0-9_-]+$') {throw 'Invalid database container.'}
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$password=[IO.File]::ReadAllText((Join-Path $root '.local/db-runtime.password')).Trim()
if($password -notmatch '^[A-Za-z0-9_-]{32,200}$') {throw 'Invalid inbox runtime password file.'}
$exists=(& docker exec $DatabaseContainer psql -X -q -A -t -U workbench -d workbench -c "select exists(select 1 from pg_roles where rolname='workbench_inbox_service')").Trim()
if($LASTEXITCODE -ne 0) {throw 'Cannot inspect existing inbox database login.'}
$sql=''
if($exists -eq 'f') {$sql="CREATE ROLE workbench_inbox_service LOGIN PASSWORD '$password';`n"}
$sql += [IO.File]::ReadAllText((Join-Path $root 'src/main/resources/db/V1__inbox.sql'))
$sql += @'

GRANT CONNECT ON DATABASE workbench TO workbench_inbox_service;
GRANT USAGE ON SCHEMA public TO workbench_inbox_service;
GRANT SELECT,INSERT,UPDATE,DELETE ON public.workbench_notifications,
  public.workbench_client_notification_receipts,public.workbench_case_notification_receipts,
  public.workbench_workflow_watches,public.workbench_workflow_review_receipts TO workbench_inbox_service;
'@
$start=[Diagnostics.ProcessStartInfo]::new('docker')
$start.UseShellExecute=$false;$start.CreateNoWindow=$true
$start.RedirectStandardInput=$true;$start.RedirectStandardOutput=$true;$start.RedirectStandardError=$true
foreach($argument in @('exec','-i',$DatabaseContainer,'psql','-X','-q','-1','-v','ON_ERROR_STOP=1','-U','workbench','-d','workbench','-f','-')) {$start.ArgumentList.Add($argument)}
$process=[Diagnostics.Process]::Start($start)
$process.StandardInput.Write($sql);$process.StandardInput.Close()
$null=$process.StandardOutput.ReadToEnd();$null=$process.StandardError.ReadToEnd()
$process.WaitForExit();$exitCode=$process.ExitCode;$process.Dispose()
if($exitCode -ne 0) {throw 'Existing-source inbox database gate failed; no credentials were printed.'}
Write-Output 'Shared inbox runtime login is ready for search-db/workbench/public; only inbox tables are granted.'
