[CmdletBinding()]
param([Parameter(Mandatory)][string]$OutputDirectory)

$ErrorActionPreference = 'Stop'
$source = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
$output = (Resolve-Path -LiteralPath $OutputDirectory).Path
$sourcePrefix = $source + [IO.Path]::DirectorySeparatorChar
$utf8 = [Text.UTF8Encoding]::new($false, $true)

function Add-SourceFile($Archive, [string]$RelativePath, [string]$EntryName = $RelativePath) {
    $item = Get-Item -LiteralPath (Join-Path $source $RelativePath)
    if ($item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        !$item.FullName.StartsWith($sourcePrefix, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Invalid package input $RelativePath"
    }
    if ($item.Extension -eq '.sh') {
        $entry = $Archive.CreateEntry($EntryName)
        $stream = $entry.Open()
        try {
            $text = [IO.File]::ReadAllText($item.FullName, $utf8).Replace("`r`n", "`n")
            if ($text.Contains("`r")) { throw "Unexpected carriage return in $RelativePath" }
            $bytes = $utf8.GetBytes($text)
            $stream.Write($bytes, 0, $bytes.Length)
        } finally { $stream.Dispose() }
    } else {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($Archive, $item.FullName, $EntryName) | Out-Null
    }
}

function Add-SourceTree($Archive, [string]$RelativePath, [string[]]$Extensions) {
    $directory = Join-Path $source $RelativePath
    foreach ($file in Get-ChildItem -LiteralPath $directory -Recurse -File | Sort-Object FullName) {
        if ($Extensions -and $file.Extension -notin $Extensions) { continue }
        $path = [IO.Path]::GetRelativePath($source, $file.FullName).Replace('\', '/')
        Add-SourceFile $Archive $path
    }
}

function Add-ApplicationRelease($Archive, [string]$Path) {
    $descriptor = Get-Content -LiteralPath (Join-Path $source "$Path/deployment/dev-deploy.json") -Raw | ConvertFrom-Json
    $files = [ordered]@{}
    foreach ($image in $descriptor.images) {
        if ($image.context -ne '.') { throw "Unexpected build context in $Path" }
        foreach ($inputPath in $image.inputs) { $files[$inputPath] = $true }
    }
    foreach ($pathName in $files.Keys) {
        if ($pathName -eq 'src/main') { Add-SourceTree $Archive "$Path/src/main" }
        else { Add-SourceFile $Archive "$Path/$pathName" }
    }
    if (Test-Path -LiteralPath (Join-Path $source "$Path/.dockerignore")) {
        Add-SourceFile $Archive "$Path/.dockerignore"
    }
    foreach ($environment in 'dev','uat','prod') { Add-SourceFile $Archive "$Path/deployment/$environment.yaml" }
    Add-SourceTree $Archive "$Path/deployment/chart"
}

function Write-Package([string]$Name, [scriptblock]$Populate) {
    $target = Join-Path $output $Name
    $temporary = Join-Path $output ('.' + [guid]::NewGuid().ToString('N') + '.zip')
    try {
        $archive = [IO.Compression.ZipFile]::Open($temporary, [IO.Compression.ZipArchiveMode]::Create)
        try { & $Populate $archive } finally { $archive.Dispose() }
        [IO.File]::Move($temporary, $target)
        Write-Output $target
    } finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary }
    }
}

$workerName = '01-uat-service-processing.zip'
$schedulerName = '02-uat-optional-scheduler.zip'
foreach ($name in $workerName, $schedulerName) {
    if (Test-Path -LiteralPath (Join-Path $output $name)) { throw "Output already exists: $name" }
}

Write-Package $workerName {
    param($archive)
    Add-SourceFile $archive 'services/shared_services/daily_processing/UAT-HANDOFF.md' 'START-HERE.md'
    Add-SourceTree $archive 'services/shared_services/daily_processing'
    Add-SourceFile $archive 'services/shared_services/batch-export/run.mjs'
    $owners = @('services/client360_service','services/cdb_service','services/inhousesystems_service','services/mastersearch_service')
    foreach ($owner in $owners) { Add-SourceTree $archive "$owner/processing" }
    foreach ($app in $owners + @('workbench_gateway_api')) { Add-ApplicationRelease $archive $app }
    Add-SourceFile $archive 'workbench_gateway_api/docs/daily-processing.md'
    Add-SourceFile $archive 'services/database_jobs/README.md'
    $gateway = 'workbench_gateway_api/deployment/gold-refresh'
    $runtime = @('batch-runtime.cjs','downstream-batch.cjs','gold-copies.cjs','gold-runner.cjs','rws-runner.cjs',
        'cdb-runner.cjs','pdpa-runner.cjs','client360-runner.cjs','mastersearch-runner.cjs','rws-files.cjs',
        'cdb-outbound.cjs','s3-outbound.cjs','rws-outbound/definition.json','001_job_checkpoint.sql',
        '002_inhousesystems_gate.sql','rws-s3-policy.json','cdb-s3-policy.json','DEPLOYMENT-INVENTORY.md')
    foreach ($file in $runtime) { Add-SourceFile $archive "$gateway/$file" }
    Add-SourceTree $archive "$gateway/rws-migrations" @('.sql')
    $tools = @('package.json','package-lock.json','database-auth.js','gold-indexes.js','gold-job-checkpoint.js',
        'migrate-client-data.js','role-names.js')
    foreach ($file in $tools) { Add-SourceFile $archive "workbench_gateway_api/tools/data-import/$file" }
    $sql = @('database/daily-processing','database/gold-delta','database/gold-client-sources',
        'database/rws/daily-processing','database/cdb/daily-processing','database/pdpa/daily-processing')
    foreach ($tree in $sql) { Add-SourceTree $archive $tree @('.sql', '.md', '.json') }
    foreach ($file in 'README.md','roles.txt','render-roles.sh','rds-check.cjs','retire-gold-fdw.sql') {
        Add-SourceFile $archive "database/$file"
    }
}

Write-Package $schedulerName {
    param($archive)
    Add-SourceFile $archive 'services/database_jobs/deployment/UAT-HANDOFF.md' 'START-HERE.md'
    Add-SourceFile $archive 'services/database_jobs/README.md'
    Add-SourceTree $archive 'services/database_jobs/deployment/chart'
    Add-SourceTree $archive 'services/database_jobs/deployment/docker'
    foreach ($file in 'dev-deploy.json','dev.yaml','uat.yaml','prod.yaml','test-chart.sh') {
        Add-SourceFile $archive "services/database_jobs/deployment/$file"
    }
}
