# Owner operation, never application startup. Fills Master Search's local Gold copies (gold.dim_account,
# gold.dim_customer, gold.dim_dealer, app_meta.source_sync) from the local gold database with the daily jobs' copy
# step, using the Master Search owner. Grant local readers access separately. There is no postgres_fdw. Install the tools first:
# `npm ci` in workbench_gateway_api/tools/data-import.
[CmdletBinding()]
param(
  # postgresql://<gold owner>:<password>@localhost:5432/gold
  [Parameter(Mandatory)][string]$GoldUrl,
  # postgresql://<mastersearch owner>:<password>@localhost:5432/mastersearch
  [Parameter(Mandatory)][string]$MastersearchUrl
)
$ErrorActionPreference='Stop'
$tool=Join-Path $PSScriptRoot '..\..\..\workbench_gateway_api\deployment\gold-refresh\gold-copies.cjs'
$env:GOLD_COPY_SOURCE_URL=$GoldUrl
$env:GOLD_COPY_TARGET_URL=$MastersearchUrl
try {
  & node $tool mastersearch
  if($LASTEXITCODE -ne 0){throw 'Master Search Gold copies failed; no credentials were logged.'}
} finally {
  Remove-Item Env:GOLD_COPY_SOURCE_URL,Env:GOLD_COPY_TARGET_URL -ErrorAction SilentlyContinue
}
Write-Output 'Master Search Gold copies refreshed.'
