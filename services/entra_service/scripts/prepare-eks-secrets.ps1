[CmdletBinding()]
param([switch]$Apply,[string]$Context,[string]$Namespace='dev')
$ErrorActionPreference='Stop'
$serviceRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$localRoot=Join-Path $serviceRoot '.local'
$apps=Get-Content -LiteralPath (Join-Path $localRoot 'applications.json') -Raw | ConvertFrom-Json
$app=@($apps | Where-Object id -eq 'workbench')
if($app.Count -ne 1){throw 'Expected one existing local Workbench registration.'}
$secret=(Get-Content -LiteralPath (Join-Path $localRoot 'client.secret') -Raw).Trim()
if($secret.Length -lt 16){throw 'The existing local Entra credential is unavailable.'}
if($Namespace -notmatch '^[a-z0-9]([-a-z0-9]*[a-z0-9])?$'){throw 'Invalid namespace.'}
$data=@{}
foreach($pair in @{ 'client.secret'=$secret; 'client-id'=[string]$app[0].clientId; 'tenant-id'=[string]$app[0].tenantId }.GetEnumerator()) {
  $data[$pair.Key]=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair.Value))
}
$payload=@{apiVersion='v1';kind='Secret';type='Opaque';metadata=@{name='shared-entra-oauth';namespace=$Namespace};data=$data}
$outputRoot=Join-Path $localRoot 'eks-bootstrap'
New-Item -ItemType Directory -Force -Path $outputRoot | Out-Null
if($IsWindows) {
  $acl=Get-Acl -LiteralPath $outputRoot
  $acl.SetAccessRuleProtection($true,$false)
  $rule=[Security.AccessControl.FileSystemAccessRule]::new([Security.Principal.WindowsIdentity]::GetCurrent().User,'FullControl','ContainerInherit,ObjectInherit','None','Allow')
  $acl.SetAccessRule($rule);Set-Acl -LiteralPath $outputRoot -AclObject $acl
} else { & chmod 700 $outputRoot; if($LASTEXITCODE -ne 0){throw 'Cannot protect bootstrap directory.'} }
$file=Join-Path $outputRoot 'oauth-seed.json'
[IO.File]::WriteAllText($file,(ConvertTo-Json -InputObject $payload -Depth 6))
if(-not $IsWindows){& chmod 600 $file}
if(-not $Apply){Write-Output 'Prepared ignored .local/eks-bootstrap/oauth-seed.json from the existing local Entra credential. No cloud changes. Use -Apply with EKS access to seed it without typing any credential.';return}
$kube=@();if($Context){$kube+=@('--context',$Context)}
$target=if($Context){$Context}else{[string](& kubectl config current-context 2>$null)}
if($target -notmatch '360-dev-eks'){throw 'Select the intended 360-dev-eks context before applying. No Secret was changed.'}
$kube+=@('--namespace',$Namespace)
function Read-ExistingSecret {
  $raw=& kubectl @kube get secret shared-entra-oauth --ignore-not-found -o json 2>&1
  if($LASTEXITCODE -ne 0){throw 'Cannot read the EKS OAuth Secret; check cluster access. No credential was changed.'}
  if(-not ($raw -join '').Trim()){return $null}
  return ($raw -join "`n" | ConvertFrom-Json)
}
$existing=Read-ExistingSecret
if(-not $existing){
  $result=& kubectl @kube create -f $file 2>&1
  $existing=Read-ExistingSecret
}
if(-not $existing){throw 'Cannot create/read the EKS OAuth Secret.'}
foreach($key in $data.Keys){if($existing.data.$key -ne $data[$key]){throw 'An existing EKS OAuth credential differs. It was preserved; rotation requires a separate explicit action.'}}
Write-Output 'EKS OAuth credential is ready and matches the existing application. No credential values were printed; existing values were not overwritten.'
