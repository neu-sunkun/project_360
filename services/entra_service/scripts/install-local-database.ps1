[CmdletBinding()]
param([string]$DatabaseContainer='workbench_appshell-search-db-1',[string]$DatabaseOwner='workbench')
$ErrorActionPreference='Stop'
$serviceRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$privateRoot=Join-Path $serviceRoot '.local'
$password=(Get-Content -LiteralPath (Join-Path $privateRoot 'sync-db.password') -Raw).Trim()
if($password -notmatch '^[a-f0-9]{64}$'){throw 'The generated sync credential is missing or invalid.'}
function Invoke-OwnerSql([string]$sql) {
  $reply=$sql | docker exec -i $DatabaseContainer psql -X -q -A -t -U $DatabaseOwner -d entra_access -v ON_ERROR_STOP=1 -v VERBOSITY=terse 2>&1
  if($LASTEXITCODE -ne 0){throw 'Directory schema installation failed; inspect the owner migration without logging credentials or row data.'}
  return ($reply -join "`n").Trim()
}
$tables=Invoke-OwnerSql "SELECT count(*) FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE';"
if($tables -ne '7'){throw 'Expected the provisioned seven-table entra_access schema; refusing to bootstrap or replace a database.'}
$exists=Invoke-OwnerSql "SELECT count(*) FROM pg_roles WHERE rolname='workbench_entra_sync';"
if($exists -ne '0'){throw 'The sync login already exists; do not rotate it or re-provision implicitly.'}
$backupRoot=Join-Path $privateRoot 'backups'
New-Item -ItemType Directory -Force -Path $backupRoot | Out-Null
$name='entra-before-service-'+[Guid]::NewGuid().ToString('N')+'.dump'
docker exec $DatabaseContainer pg_dump -U $DatabaseOwner -d entra_access --format=custom "--file=/tmp/$name"
if($LASTEXITCODE -ne 0){throw 'Pre-migration backup failed.'}
docker cp "${DatabaseContainer}:/tmp/$name" (Join-Path $backupRoot $name) | Out-Null
if($LASTEXITCODE -ne 0){throw 'Cannot retain the private pre-migration backup.'}
Invoke-OwnerSql "CREATE ROLE workbench_entra_sync LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD '$password';" | Out-Null
Invoke-OwnerSql (Get-Content -LiteralPath (Join-Path $serviceRoot 'database/000_access_cache.sql') -Raw) | Out-Null
Invoke-OwnerSql (Get-Content -LiteralPath (Join-Path $serviceRoot 'database/001_directory_sync.sql') -Raw) | Out-Null
Invoke-OwnerSql (Get-Content -LiteralPath (Join-Path $serviceRoot 'database/002_sync_privileges.sql') -Raw) | Out-Null
$after=Invoke-OwnerSql "SELECT count(*) FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE';"
if($after -ne '7'){throw 'Unexpected schema inventory after installation.'}
Write-Output 'Directory migration and restricted sync login installed. Seven RBAC tables retained; private pre-migration backup saved. No directory refresh was run.'
