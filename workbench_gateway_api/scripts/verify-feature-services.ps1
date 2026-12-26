param([string]$WorkspaceRoot=(Split-Path -Parent (Split-Path -Parent $PSScriptRoot)))
$ErrorActionPreference='Stop'
$key=(Get-Content -Raw -LiteralPath (Join-Path $WorkspaceRoot 'workbench_backend/.local/feature-services/channel.key')).Trim()
# Synthetic principal for private read-only probes; never an Entra login or an RBAC bypass.
$identity=@{provider='fixture';oid='service-readonly-probe';name='Service read-only probe';roles=@('reviewer');claims=@{}} | ConvertTo-Json -Compress
$encoded=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($identity)).TrimEnd('=').Replace('+','-').Replace('/','_')
$headers=@{'X-Workbench-Service-Key'=$key;'X-Workbench-Identity'=$encoded}
$script:checks=0
function Read-Api([int]$Port,[string]$Path,$Body=$null) {
  $arguments=@{Uri=('http://127.0.0.1:'+$Port+$Path);Headers=$headers;TimeoutSec=120}
  if($null -ne $Body){$arguments.Method='POST';$arguments.ContentType='application/json';$arguments.Body=($Body | ConvertTo-Json -Depth 20 -Compress)}
  $value=Invoke-RestMethod @arguments;$script:checks++;return $value
}
foreach($port in @(4011,4012,4013,4015)) {Read-Api $port '/ready' | Out-Null}
$clients=Read-Api 4011 '/api/client-information/clients?size=2'
Read-Api 4011 '/api/client-information/account-categories' | Out-Null
if($clients.items.Count) {
  $account=[Uri]::EscapeDataString([string]$clients.items[0].accountId)
  Read-Api 4011 ('/api/client-information/accounts/'+$account) | Out-Null
  Read-Api 4011 ('/api/client-information/clients/by-account/'+$account) | Out-Null
}
Read-Api 4012 '/api/master-search/columns' | Out-Null
$spec=@{criteria=@(@{column='accountNumber';matchType='PATTERN';value='*'});resultColumns=@('accountNumber','accountName');sortColumn='accountNumber'}
$definition=Read-Api 4012 '/internal/reports/validate' @{parameters=$spec}
$count=Read-Api 4012 '/internal/reports/count' @{parameters=$definition.value}
if($null -eq $count.value -or [long]$count.value -lt 0){throw 'Invalid Master Search count.'}
Read-Api 4012 '/api/master-search/eam?accountNumber=NONEXISTENT-FIXTURE' | Out-Null
$pdpa=Read-Api 4013 '/api/inhouse-systems/pdpa/accounts?size=2'
Read-Api 4013 '/api/inhouse-systems/pdpa/account-groups' | Out-Null
if($pdpa.items.Count) {
  $record=$pdpa.items[0];$path='/api/inhouse-systems/pdpa/existing-accounts/consent?accountNumber='+[Uri]::EscapeDataString([string]$record.accountNumber)
  if($null -ne $record.applicantIndex){$path+='&applicantIndex='+$record.applicantIndex}
  Read-Api 4013 $path | Out-Null
}
Read-Api 4013 '/api/inhouse-systems/pdpa/audit-history/search' @{size=2} | Out-Null
$day=(Get-Date).ToString('yyyy-MM-dd')
Read-Api 4013 '/api/inhouse-systems/pdpa/reports/preview' @{action='CREATE';endDate=$day} | Out-Null
Read-Api 4013 '/api/inhouse-systems/rws/accounts?size=2' | Out-Null
Read-Api 4013 '/api/inhouse-systems/rws/channels' | Out-Null
Read-Api 4013 '/api/inhouse-systems/rws/reports/preview' @{action='OPENING';endDate=$day} | Out-Null
Read-Api 4015 '/api/exports/reports' | Out-Null
# No search-history writes, export enqueue, consent mutation or notification publication.
Write-Host ('Passed '+$script:checks+' private read-only HTTP/database checks. No business rows or credentials printed.')
