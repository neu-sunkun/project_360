# Read-only parity probes. Files contain response hashes/counts, never account records.
[CmdletBinding()]
param(
  [ValidateSet('Capture','Compare')][string]$Mode='Compare',
  [Parameter(Mandatory)][string]$BaselinePath,
  [string]$DatabaseContainer='workbench_appshell-search-db-1'
)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$key=[IO.File]::ReadAllText((Join-Path $repo '.local/service.key')).Trim()
$identity=@{provider='fixture';oid='mastersearch-fdw-readonly';roles=@('reviewer');claims=@{}}|ConvertTo-Json -Compress
$encoded=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($identity)).TrimEnd('=').Replace('+','-').Replace('/','_')
$headers=@{'X-Workbench-Service-Key'=$key;'X-Workbench-Identity'=$encoded}
function Scalar([string]$Database,[string]$Sql) {
  $value=& docker exec $DatabaseContainer psql -X -U workbench -d $Database -At -v ON_ERROR_STOP=1 -c $Sql 2>&1
  if($LASTEXITCODE -ne 0){throw 'Read-only metadata/account selection failed; no records logged.'}
  return ($value -join '').Trim()
}
function Fingerprint([string]$Path,$Body=$null) {
  $arguments=@{Uri=('http://127.0.0.1:4012'+$Path);Headers=$headers;TimeoutSec=120}
  if($null -ne $Body){$arguments.Method='POST';$arguments.ContentType='application/json';$arguments.Body=$Body|ConvertTo-Json -Depth 15 -Compress}
  $response=Invoke-WebRequest @arguments
  $text=if($response.Content -is [byte[]]){[Text.Encoding]::UTF8.GetString($response.Content)}else{[string]$response.Content}
  return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($text)))
}
$account=Scalar 'gold' "select account_number from gold.dim_account where account_group_code is not null and account_number is not null order by account_id limit 1"
$eam=Scalar 'gold' "select a.account_number from gold.dim_account a join gold.dim_dealer d on d.dealer_code=a.dealer_code where a.account_group_code is not null and d.dealer_code like 'E%' and a.account_number is not null order by a.account_id limit 1"
if(!$account){throw 'No account available for read-only parity check.'}
function Definition([string]$Column,[string]$Match,[string]$Value) {
  return @{criteria=@(@{column=$Column;matchType=$Match;value=$Value});resultColumns=@('accountNumber','accountName','accountStatus','accountGroupCode','clientName');sortColumn='accountNumber'}
}
$state=[ordered]@{
  allCount=Fingerprint '/internal/reports/count' @{parameters=(Definition 'accountNumber' 'PATTERN' '*')}
  closedCount=Fingerprint '/internal/reports/count' @{parameters=(Definition 'accountStatus' 'EXACT' 'CLOSED')}
  rows=Fingerprint '/internal/reports/rows' @{parameters=(Definition 'accountNumber' 'EXACT' $account)}
  favourites=[long](Scalar 'mastersearch' 'select count(*) from public.master_search_favourites')
  history=[long](Scalar 'mastersearch' 'select count(*) from public.master_search_history')
}
if($eam){$state['eam']=Fingerprint ('/api/master-search/eam?accountNumber='+[Uri]::EscapeDataString($eam))}
if($Mode -eq 'Capture'){
  if(Test-Path -LiteralPath $BaselinePath){throw 'Refusing to overwrite an existing baseline.'}
  [IO.File]::WriteAllText($BaselinePath,($state|ConvertTo-Json))
  Write-Output 'Captured search/count/EAM response hashes and preset/history counts; no account data saved.'
} else {
  $before=Get-Content -LiteralPath $BaselinePath -Raw|ConvertFrom-Json
  foreach($name in $state.Keys){
    if($before.$name -ne $state[$name]){throw "Parity mismatch for $name; inspect locally before proceeding."}
    Write-Output "PASS preserved $name"
  }
  $status=Invoke-RestMethod -Uri 'http://127.0.0.1:4012/api/master-search/source-status' -Headers $headers -TimeoutSec 60
  if(!$status.connected -or $status.database -ne 'mastersearch'){throw 'Master Search own-database source status failed.'}
  Write-Output 'PASS sole mastersearch connection and gold refresh status'
}
