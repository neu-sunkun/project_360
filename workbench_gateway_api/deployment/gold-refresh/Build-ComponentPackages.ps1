# Requires PowerShell 7 and npm. Generates source ZIPs, without contacting EKS.
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$OutputDirectory,
    [ValidateSet('All','Gold','Rws','Cdb','Pdpa')][string]$Component='All'
)
$ErrorActionPreference='Stop'
$workspace=(Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$output=(Resolve-Path -LiteralPath $OutputDirectory).Path
# Preserve the existing directory layout inside the operator ZIPs.
$prefix='workbench_gateway_api/deployment/gold-refresh'
$tools='workbench_gateway_api/tools/data-import'
$rws='database/rws/daily-processing'
$cdb='database/cdb/daily-processing'
$pdpa='database/pdpa/daily-processing'
$npm=(Get-Command npm.cmd,npm -ErrorAction SilentlyContinue | Select-Object -First 1).Source
if (-not $npm) { throw 'npm is required to generate component lockfiles.' }
$settings=Get-Content (Join-Path $PSScriptRoot 'settings.example.json') -Raw | ConvertFrom-Json
$operatorPackage=Get-Content (Join-Path $workspace "$tools/package.json") -Raw | ConvertFrom-Json
$utf8=[Text.UTF8Encoding]::new($false)

function Get-OwnerFiles([string]$Directory) {
    Get-ChildItem -LiteralPath (Join-Path $workspace $Directory) -File |
        Where-Object Extension -In '.sql','.md' | ForEach-Object { "$Directory/$($_.Name)" }
}

$packages=@(
    @{
        Stage='Gold'; Archive='01-eks-gold-cronjob-wait-chain.zip'; Template='cronjob.template.json'; Runner='gold-runner.cjs'
        Dependencies=@('pg','pg-copy-streams','dotenv')
        Settings=@('credentialsSecret','publicationReaderSecret','goldServiceAccountName','goldCoordinatorServiceAccountName','redshiftPort')
        Runtime=@('kubernetes.cjs','gold-coordinator.cjs')
        OwnerFiles=@("$prefix/001_job_checkpoint.sql",
            'database/gold-delta/001_gold_delta.sql','database/gold-delta/004_account_numbers_timezone.sql',
            'database/gold-delta/006_remove_previous_account_number.sql','database/gold-delta/008_subs8_specind2.sql',
            'database/gold-client-sources/003_verify_import.sql','database/gold-client-sources/004_subs8_mirror_columns.sql')
    },
    @{
        Stage='Rws'; Archive='02-eks-rws-cronjob-wait-chain-retention.zip'; Template='inhousesystems.cronjob.template.json'; Runner='rws-runner.cjs'
        Dependencies=@('pg','@aws-sdk/client-s3','csv-parse')
        Settings=@('publicationReaderSecret','rwsCredentialsSecret','inhousesystemsServiceAccountName','rwsS3Bucket','rwsS3Region','rwsS3RoleArn')
        Runtime=@('downstream-batch.cjs','rws-files.cjs','s3-outbound.cjs','rws-outbound/definition.json')
        OwnerFiles=@("$prefix/002_inhousesystems_gate.sql","$prefix/rws-s3-policy.json","$prefix/rws-migrations/023_utrade_import.sql",
            "$prefix/rws-migrations/024_outbound.sql","$prefix/rws-outbound/export.sql",
            'database/gold-client-sources/002_verify_read_access.sql',
            'database/gold-delta/003_verify_read_access.sql')+@(Get-OwnerFiles $rws)
    },
    @{
        Stage='Cdb'; Archive='03-eks-cdb-cronjob-wait-chain.zip'; Template='cdb.cronjob.template.json'; Runner='cdb-runner.cjs'
        Dependencies=@('pg','@aws-sdk/client-s3')
        Settings=@('cdbPublicationReaderSecret','cdbCredentialsSecret','cdbServiceAccountName','cdbS3Bucket','cdbS3Region','cdbS3RoleArn')
        Runtime=@('downstream-batch.cjs','cdb-outbound.cjs','s3-outbound.cjs')
        OwnerFiles=@("$prefix/cdb-s3-policy.json","$cdb/outbound/third_party_rows.sql")+@(Get-OwnerFiles $cdb)
    },
    @{
        Stage='Pdpa'; Archive='04-eks-pdpa-cronjob-wait-chain.zip'; Template='pdpa.cronjob.template.json'; Runner='pdpa-runner.cjs'
        Dependencies=@('pg')
        Settings=@('publicationReaderSecret','pdpaCredentialsSecret','pdpaServiceAccountName')
        Runtime=@('downstream-batch.cjs')
        OwnerFiles=@(Get-OwnerFiles $pdpa)
    }
)
if ($Component -ne 'All') { $packages=@($packages | Where-Object { $_.Stage -eq $Component }) }

function Copy-PackageFile([string]$Root,[string]$Source,[string]$Destination=$Source) {
    $relativeSource=$Source -replace '^workbench_backend/', 'workbench_gateway_api/'
    $sourcePath=(Resolve-Path -LiteralPath (Join-Path $workspace $relativeSource)).Path
    $targetPath=[IO.Path]::GetFullPath((Join-Path $Root $Destination))
    $separator=[IO.Path]::DirectorySeparatorChar
    if (-not $sourcePath.StartsWith($workspace+$separator,[StringComparison]::OrdinalIgnoreCase) -or
        -not $targetPath.StartsWith($Root+$separator,[StringComparison]::OrdinalIgnoreCase)) {
        throw 'Package file must stay in the workspace and its assigned staging directory.'
    }
    [IO.Directory]::CreateDirectory((Split-Path $targetPath)) | Out-Null
    Copy-Item -LiteralPath $sourcePath -Destination $targetPath
}

foreach ($package in $packages) {
    if (Test-Path -LiteralPath (Join-Path $output $package.Archive)) { throw "Output already exists: $($package.Archive)" }
}
$scratchName='eks-components-'+[guid]::NewGuid().ToString('N')
$scratch=Join-Path $output $scratchName
[IO.Directory]::CreateDirectory($scratch) | Out-Null
try {
    foreach ($package in $packages) {
        $stage=$package.Stage
        $stageRoot=Join-Path $scratch $stage
        $runtime='image/runtime/deployment/gold-refresh'
        Copy-PackageFile $stageRoot "$prefix/packages/$stage.md" 'START-HERE.md'
        Copy-PackageFile $stageRoot "$prefix/Render.ps1"
        Copy-PackageFile $stageRoot "$prefix/$($package.Template)"
        foreach ($file in $package.OwnerFiles) { Copy-PackageFile $stageRoot $file }
        $dockerfile=if ($stage -eq 'Gold') { 'Dockerfile.gold' } else { 'Dockerfile.component' }
        Copy-PackageFile $stageRoot "$prefix/$dockerfile" 'image/Dockerfile'
        Copy-PackageFile $stageRoot "$prefix/$($package.Runner)" "$runtime/run.cjs"
        Copy-PackageFile $stageRoot "$prefix/$($package.Runner)" "$runtime/$($package.Runner)"
        $owner= switch ($stage) {
            'Gold' { 'client360_service' }
            'Rws' { 'inhousesystems_service' }
            'Pdpa' { 'inhousesystems_service' }
            'Cdb' { 'cdb_service' }
        }
        Copy-PackageFile $stageRoot "services/$owner/processing/$($package.Runner)" "$runtime/owner-$($package.Runner)"
        Copy-PackageFile $stageRoot "$prefix/recover.cjs" "$runtime/recover.cjs"
        Copy-PackageFile $stageRoot "$prefix/batch-runtime.cjs" "$runtime/batch-runtime.cjs"
        Copy-PackageFile $stageRoot "$tools/gold-job-checkpoint.js" 'image/runtime/tools/data-import/gold-job-checkpoint.js'
        Copy-PackageFile $stageRoot "$tools/role-names.js" 'image/runtime/tools/data-import/role-names.js'
        foreach ($file in $package.Runtime) { Copy-PackageFile $stageRoot "$prefix/$file" "$runtime/$file" }
        Copy-PackageFile $stageRoot "$tools/database-auth.js" 'image/runtime/tools/data-import/database-auth.js'
        Copy-PackageFile $stageRoot "$tools/gold-indexes.js" 'image/runtime/tools/data-import/gold-indexes.js'
        if ($stage -ne 'Gold') {
            Copy-PackageFile $stageRoot "$prefix/gold-copies.cjs" "$runtime/gold-copies.cjs"
        }
        if ($stage -eq 'Gold') {
            Copy-PackageFile $stageRoot "$tools/migrate-client-data.js" 'image/runtime/tools/data-import/migrate-client-data.js'
            Copy-PackageFile $stageRoot 'services/client360_service/processing/gold-import.cjs' 'image/runtime/tools/data-import/gold-import.cjs'
        }
        if ($stage -in 'Rws','Cdb') {
            Copy-PackageFile $stageRoot 'services/shared_services/batch-export/run.mjs' "$runtime/batch-export/run.mjs"
        }
        if ($stage -eq 'Cdb') {
            foreach ($file in @('definition.json','export.sql')) { Copy-PackageFile $stageRoot "$cdb/outbound/$file" "$runtime/cdb-outbound/$file" }
        }

        $stageSettings=[ordered]@{}
        foreach ($name in (@('namespace','rolePrefix','image','caConfigMap','runAsUser','runAsGroup','imagePullSecrets','podLabels')+$package.Settings)) {
            $stageSettings[$name]=$settings.$name
        }
        $stageSettings.image="REPLACE_WITH_$($stage.ToUpperInvariant())_IMAGE_AND_TAG_OR_DIGEST"
        [IO.File]::WriteAllText((Join-Path $stageRoot "$prefix/settings.example.json"),($stageSettings | ConvertTo-Json -Depth 10)+[Environment]::NewLine,$utf8)
        $imageDir=Join-Path $stageRoot 'image'
        $dependencies=[ordered]@{}
        foreach ($name in $package.Dependencies) { $dependencies[$name]=$operatorPackage.dependencies.$name }
        $descriptor=[ordered]@{name="workbench-$($stage.ToLowerInvariant())-job";version='1.0.0';private=$true;dependencies=$dependencies}
        [IO.File]::WriteAllText((Join-Path $imageDir 'package.json'),($descriptor | ConvertTo-Json -Depth 5)+[Environment]::NewLine,$utf8)
        Copy-PackageFile $stageRoot "$tools/package-lock.json" 'image/package-lock.json'
        & $npm --prefix $imageDir install --package-lock-only --offline --ignore-scripts --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw "Could not prepare the $stage package lock." }
        [IO.Compression.ZipFile]::CreateFromDirectory($stageRoot,(Join-Path $scratch $package.Archive))
    }
    foreach ($package in $packages) {
        Move-Item -LiteralPath (Join-Path $scratch $package.Archive) -Destination (Join-Path $output $package.Archive)
    }
} finally {
    $resolved=(Resolve-Path -LiteralPath $scratch).Path
    if ($resolved.StartsWith($output+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -and
        (Split-Path $resolved -Leaf) -eq $scratchName) { Remove-Item -LiteralPath $resolved -Recurse -Force }
}
