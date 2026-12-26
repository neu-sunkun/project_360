#requires -Version 7.0
[CmdletBinding()]
param([Parameter(Mandatory)][string]$BackupDirectory)
$ErrorActionPreference='Stop'
foreach($container in @('workbench_backend-api-1','workbench_shared_inbox-inbox-1')) {
    $running=(& docker inspect $container --format '{{.State.Running}}').Trim()
    if($LASTEXITCODE -ne 0 -or $running -ne 'false') {throw 'Pause gateway and shared inbox writes before verifying the original source.'}
}
New-Item -ItemType Directory -Force -Path $BackupDirectory | Out-Null
$backup=(Resolve-Path -LiteralPath $BackupDirectory).Path
function Export-PrivateRows([string]$Container,[string]$User,[string]$Database,[string]$Table,[string]$Columns,[string]$File) {
    if(Test-Path -LiteralPath $File) {throw 'Use a fresh private verification directory.'}
    $sql="COPY (SELECT * FROM (SELECT $Columns FROM $Table) t ORDER BY md5(row_to_json(t)::text)) TO STDOUT WITH (FORMAT csv)"
    $start=[Diagnostics.ProcessStartInfo]::new('docker')
    $start.UseShellExecute=$false;$start.CreateNoWindow=$true;$start.RedirectStandardOutput=$true;$start.RedirectStandardError=$true
    foreach($argument in @('exec','-e','PGOPTIONS=-c timezone=UTC -c statement_timeout=30000',$Container,'psql','-X','-q','-A','-t','-v','ON_ERROR_STOP=1','-U',$User,'-d',$Database,'-c',$sql)) {$start.ArgumentList.Add($argument)}
    $process=[Diagnostics.Process]::Start($start);$output=[IO.File]::Create($File)
    try {$process.StandardOutput.BaseStream.CopyTo($output)} finally {$output.Dispose()}
    $null=$process.StandardError.ReadToEnd();$process.WaitForExit();$exitCode=$process.ExitCode;$process.Dispose()
    if($exitCode -ne 0) {throw 'Private inbox snapshot failed; no record data was printed.'}
}
$tables=@(
    @{current='notification';original='workbench_notifications';columns='id,recipient_key,source,event_type,event_id,title,preview,target_path,created_at,read_at'},
    @{current='case_receipt';original='workbench_case_notification_receipts';columns='event_id,recipient_key,received_at'},
    @{current='client_receipt';original='workbench_client_notification_receipts';columns='source,event_type,event_id,recipient_key,received_at'},
    @{current='workflow_watch';original='workbench_workflow_watches';columns='workflow_id,recipient_key,created_at'},
    @{current='workflow_receipt';original='workbench_workflow_review_receipts';columns='event_id,received_at'}
)
$manifest=@()
foreach($table in $tables) {
    $current=Join-Path $backup "$($table.current).current.csv"
    $original=Join-Path $backup "$($table.current).original.csv"
    Export-PrivateRows 'workbench_shared_inbox-inbox-db-1' 'inbox_owner' 'inbox' "inbox.$($table.current)" $table.columns $current
    Export-PrivateRows 'workbench_appshell-search-db-1' 'workbench' 'workbench' "public.$($table.original)" $table.columns $original
    $hash=(Get-FileHash -LiteralPath $current -Algorithm SHA256).Hash
    if($hash -ne (Get-FileHash -LiteralPath $original -Algorithm SHA256).Hash) {
        throw 'Current inbox state differs from the preserved original; reconcile before changing the datasource.'
    }
    $manifest+=@{table=$table.original;sha256=$hash}
    Write-Output "$($table.original): current and original state match"
}
[IO.File]::WriteAllText((Join-Path $backup 'manifest.json'),($manifest|ConvertTo-Json))
Write-Output 'Original search-db/workbench/public state verified; no record changes were needed.'
