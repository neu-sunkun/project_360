[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$KubeconfigPath,
    [Parameter(Mandatory=$true)][string]$GoldImage,
    [string]$OpenSsl = 'openssl'
)
$ErrorActionPreference='Stop'
$context='kind-gold-wait-handoff'
$config=(Resolve-Path -LiteralPath $KubeconfigPath).Path
$cluster=kubectl --kubeconfig $config --context $context config view --minify -o json | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $cluster.clusters[0].name -ne $context -or
    $cluster.clusters[0].cluster.server -notmatch '^https://127\.0\.0\.1:\d+$') {
    throw 'Use the dedicated local kind-gold-wait-handoff kubeconfig.'
}
$namespace='gold-handoff-'+[guid]::NewGuid().ToString('N').Substring(0,10)
$clusterScope=@('--kubeconfig',$config,'--context',$context)
$scope=$clusterScope+@('-n',$namespace)
$package=Split-Path $PSScriptRoot
$scratch=Join-Path (Split-Path $config) $namespace
[IO.Directory]::CreateDirectory($scratch) | Out-Null

function Kube {
    $result=kubectl @scope @args
    if ($LASTEXITCODE -ne 0) { throw "Fixture Kubernetes request failed: $($args -join ' ')." }
    $result
}
function Create-Resource($resource) {
    $resource | ConvertTo-Json -Depth 60 -Compress | kubectl @scope create -f - | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Could not create fixture $($resource.metadata.name)." }
}
function Sql([string]$Database,[string]$Statement,[string[]]$Variables=@()) {
    $result=$Statement | kubectl @scope exec -i fixture-db -- psql -X -v ON_ERROR_STOP=1 -U fixture -d $Database -At @Variables
    if ($LASTEXITCODE -ne 0) { throw "Fixture SQL failed on $Database." }
    $result
}
function Secret([string]$Name,$Values) {
    Create-Resource @{kind='Secret';apiVersion='v1';metadata=@{name=$Name};stringData=$Values}
}
function Require-Equal($Actual,$Expected,[string]$Message) {
    if ($Actual -cne $Expected) { throw $Message }
}

kubectl @clusterScope create namespace $namespace | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not create a dedicated test namespace.' }
try {
    $key=Join-Path $scratch 'tls.key'
    $certificate=Join-Path $scratch 'tls.crt'
    & $OpenSsl req -x509 -newkey rsa:2048 -nodes -days 1 -subj '/CN=fixture-db' -addext 'subjectAltName=DNS:fixture-db' -keyout $key -out $certificate 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Could not provision the test TLS certificate.' }
    $trust=[IO.File]::ReadAllText($certificate)
    Secret 'fixture-tls' @{'tls.key'=[IO.File]::ReadAllText($key);'tls.crt'=$trust}
    Create-Resource @{kind='ConfigMap';apiVersion='v1';metadata=@{name='fixture-ca'};data=@{'ca-bundle.pem'=$trust}}
    Create-Resource @{kind='Service';apiVersion='v1';metadata=@{name='fixture-db'};
        spec=@{selector=@{fixture='gold-db'};ports=@(@{port=5432;targetPort=5432})}}
    Create-Resource @{kind='Pod';apiVersion='v1';metadata=@{name='fixture-db';labels=@{fixture='gold-db'}};
        spec=@{containers=@(@{name='db';image='postgres:15';imagePullPolicy='Never';
            command=@('sh','-ec','mkdir -p /tmp/tls; cp /fixture/tls.* /tmp/tls/; chown postgres /tmp/tls/tls.*; chmod 600 /tmp/tls/tls.key; exec docker-entrypoint.sh postgres -c ssl=on -c ssl_cert_file=/tmp/tls/tls.crt -c ssl_key_file=/tmp/tls/tls.key');
            env=@(@{name='POSTGRES_USER';value='fixture'},@{name='POSTGRES_PASSWORD';value='fixture-only'});
            readinessProbe=@{exec=@{command=@('pg_isready','-h','127.0.0.1','-U','fixture')};periodSeconds=2};
            volumeMounts=@(@{name='tls';mountPath='/fixture';readOnly=$true})});
        volumes=@(@{name='tls';secret=@{secretName='fixture-tls'}})}}
    Kube wait --for=condition=ready pod/fixture-db --timeout=90s
    Sql postgres @'
CREATE DATABASE gold;
CREATE DATABASE source_fixture;
CREATE ROLE client360_gold_reader NOLOGIN;
CREATE ROLE cdb_gold_reader NOLOGIN;
CREATE ROLE mastersearch_gold_reader NOLOGIN;
CREATE ROLE gold_refresh_writer LOGIN PASSWORD 'fixture-only';
ALTER DATABASE gold OWNER TO gold_refresh_writer;
CREATE ROLE inhousesystems_gold_reader LOGIN PASSWORD 'reader-only';
ALTER ROLE inhousesystems_gold_reader SET default_transaction_read_only=on;
'@ | Out-Null
    Sql gold @'
SET ROLE gold_refresh_writer;
CREATE SCHEMA app_meta;
CREATE TABLE app_meta.source_sync(source text PRIMARY KEY,completed_at timestamptz NOT NULL,row_counts jsonb NOT NULL);
INSERT INTO app_meta.source_sync VALUES('gold','2020-01-01','{}');
'@ | Out-Null
    Sql gold (Get-Content (Join-Path $package '001_job_checkpoint.sql') -Raw) | Out-Null
    Sql source_fixture (Get-Content (Join-Path $PSScriptRoot 'gold-source-fixture.sql') -Raw) | Out-Null
    $tls='?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem'
    Secret 'fixture-writer' @{CLIENT_DATA_ADMIN_URL="postgresql://gold_refresh_writer:fixture-only@fixture-db/gold$tls";REDSHIFT_HOST='fixture-db';
        REDSHIFT_DATABASE='source_fixture';REDSHIFT_USERNAME='fixture';REDSHIFT_PASSWORD='fixture-only'}
    Secret 'fixture-reader' @{GOLD_PUBLICATION_DATABASE_URL="postgresql://inhousesystems_gold_reader:reader-only@fixture-db/gold$tls"}

    $settings=@{namespace=$namespace;image=$GoldImage;caConfigMap='fixture-ca';runAsUser=1000;runAsGroup=1000;
        redshiftPort=5432;credentialsSecret='fixture-writer';publicationReaderSecret='fixture-reader';
        goldServiceAccountName='gold-writer';goldCoordinatorServiceAccountName='gold-coordinator'}
    $settingsPath=Join-Path $scratch 'settings.json'
    $manifest=Join-Path $scratch 'gold.rendered.json'
    $settings | ConvertTo-Json | Set-Content -LiteralPath $settingsPath
    & (Join-Path $package 'Render.ps1') -Component Gold -DispatchRws -DispatchCdb -DispatchPdpa -SettingsPath $settingsPath -OutputPath $manifest
    $resources=Get-Content $manifest -Raw | ConvertFrom-Json
    $workerConfig=$resources.items | Where-Object { $_.kind -eq 'ConfigMap' -and $_.metadata.name -eq 'gold-refresh-worker' }
    $workerSpec=$workerConfig.data.'spec.json' | ConvertFrom-Json
    $workerSpec.backoffLimit=0
    $workerConfig.data.'spec.json'=$workerSpec | ConvertTo-Json -Depth 60 -Compress
    ($resources.items | Where-Object kind -eq 'CronJob').spec.jobTemplate.spec.backoffLimit=0
    $resources | ConvertTo-Json -Depth 60 | Set-Content -LiteralPath $manifest
    Kube apply -f $manifest

    # Run a read-only child fixture with the production entrypoint contract.
    # It verifies the actual committed checkpoint without calling RWS/CDB business SQL or S3.
    $verify=@'
const {Client}=require('/opt/workbench/tools/data-import/node_modules/pg');
const {readCheckpoint}=require('/opt/workbench/tools/data-import/gold-job-checkpoint');
const assert=require('node:assert/strict');
(async()=>{
  const env=process.env;
  const client=new Client({connectionString:env.GOLD_PUBLICATION_DATABASE_URL,options:'-c timezone=UTC -c default_transaction_read_only=on'});
  await client.connect();
  try {
    const row=await readCheckpoint(client,{namespace:env.EXPECTED_GOLD_JOB_NAMESPACE,name:env.EXPECTED_GOLD_JOB_NAME});
    assert.ok(row?.is_current);
    assert.equal(row.source_completed_at,env.EXPECTED_GOLD_SOURCE_COMPLETED_AT);
    assert.equal(row.publication_date,env.EXPECTED_GOLD_PUBLICATION_DATE);
    if (env.FIXTURE_FAIL_CDB==='true') throw new Error('Synthetic CDB delivery failure');
    console.log('Verified committed checkpoint for '+env.EXPECTED_GOLD_JOB_NAME);
  } finally {await client.end();}
})().catch(error=>{console.error(error.code||'CHECKPOINT_ASSERTION_FAILED');process.exitCode=1;});
'@
    Create-Resource @{kind='ConfigMap';apiVersion='v1';metadata=@{name='fixture-child-code'};data=@{'run.cjs'=$verify}}
    foreach ($mode in @('inhousesystems','cdb','pdpa')) {
        $template=Get-Content -LiteralPath (Join-Path $package "$mode.cronjob.template.json") -Raw | ConvertFrom-Json
        $template.spec.jobTemplate.spec.backoffLimit=0
        $childPod=$template.spec.jobTemplate.spec.template.spec
        $childPod.securityContext | Add-Member -NotePropertyName runAsUser -NotePropertyValue 1000
        $childPod.securityContext | Add-Member -NotePropertyName runAsGroup -NotePropertyValue 1000
        $child=$childPod.containers[0]
        $child | Add-Member -NotePropertyName image -NotePropertyValue $GoldImage
        $child.env+=@{name='GOLD_PUBLICATION_DATABASE_URL';valueFrom=@{secretKeyRef=@{name='fixture-reader';key='GOLD_PUBLICATION_DATABASE_URL'}}}
        $childPod.volumes+=@(
            @{name='database-ca';configMap=@{name='fixture-ca'}},
            @{name='fixture-code';configMap=@{name='fixture-child-code'}}
        )
        $child.volumeMounts+=@{name='fixture-code';mountPath='/opt/workbench/deployment/gold-refresh/run.cjs';subPath='run.cjs';readOnly=$true}
        Create-Resource $template
    }

    Kube create job gold-coordinator-ok --from=cronjob/gold-daily-refresh
    Kube wait --for=condition=complete job/gold-coordinator-ok --timeout=120s
    Kube logs job/gold-coordinator-ok -c coordinator
    $workers=(Kube get jobs -l 'batch.workbench/coordinator-job=gold-coordinator-ok' -o json | ConvertFrom-Json).items
    Require-Equal $workers.Count 1 'Expected one Gold worker.'
    $worker=$workers[0]
    $workerName=$worker.metadata.name
    $marker=Sql gold "SELECT source_completed_at::text FROM app_meta.gold_refresh_job WHERE job_namespace='$namespace' AND job_name='$workerName';"
    if (-not $marker) { throw 'The actual importer did not save the worker checkpoint.' }
    $children=(Kube get jobs -l "batch.workbench/gold-job=$workerName" -o json | ConvertFrom-Json).items
    Require-Equal $children.Count 3 'Expected RWS, CDB and PDPA Jobs.'
    $cdb=$children | Where-Object {$_.metadata.name -like 'cdb-gold-*'}
    $pdpa=$children | Where-Object {$_.metadata.name -like 'pdpa-gold-*'}
    if (-not $cdb.status.completionTime -or
        [DateTimeOffset]$pdpa.metadata.creationTimestamp -lt [DateTimeOffset]$cdb.status.completionTime) {
        throw 'PDPA was created before CDB completed.'
    }
    foreach ($child in $children) {
        Require-Equal $child.metadata.annotations.'batch.workbench/gold-publication' $marker 'Child received the wrong PostgreSQL timestamp.'
        if ([DateTimeOffset]$child.metadata.creationTimestamp -lt [DateTimeOffset]$worker.status.completionTime) {
            throw 'A downstream Job was created before Gold completed.'
        }
        Kube wait --for=condition=complete "job/$($child.metadata.name)" --timeout=90s
        Kube logs "job/$($child.metadata.name)" -c processing
    }
    Write-Output 'PASS: real importer and checkpoint gated RWS and CDB, and CDB completion gated PDPA.'

    Kube set env cronjob/cdb-daily-processing FIXTURE_FAIL_CDB=true
    Kube create job gold-coordinator-cdb-fail --from=cronjob/gold-daily-refresh
    Kube wait --for=condition=failed job/gold-coordinator-cdb-fail --timeout=120s
    $worker=(Kube get jobs -l 'batch.workbench/coordinator-job=gold-coordinator-cdb-fail' -o json | ConvertFrom-Json).items[0]
    $children=(Kube get jobs -l "batch.workbench/gold-job=$($worker.metadata.name)" -o json | ConvertFrom-Json).items
    Require-Equal $children.Count 2 'A failed CDB run should create only RWS and CDB.'
    if ($children | Where-Object {$_.metadata.name -like 'pdpa-gold-*'}) { throw 'A failed CDB Job created PDPA.' }
    $cdb=(Kube get job ($children | Where-Object {$_.metadata.name -like 'cdb-gold-*'}).metadata.name -o json | ConvertFrom-Json)
    if (-not ($cdb.status.conditions | Where-Object {$_.type -eq 'Failed' -and $_.status -eq 'True'})) {
        throw 'Expected an actual failed CDB Job.'
    }
    Kube logs job/gold-coordinator-cdb-fail -c coordinator
    Write-Output 'PASS: a failed CDB delivery left PDPA uncreated.'

    Sql source_fixture 'UPDATE gold.dim_account_marketinfo SET account_id=99;' | Out-Null
    Kube create job gold-coordinator-fail --from=cronjob/gold-daily-refresh
    Kube wait --for=condition=failed job/gold-coordinator-fail --timeout=90s
    $workers=(Kube get jobs -l 'batch.workbench/coordinator-job=gold-coordinator-fail' -o json | ConvertFrom-Json).items
    Require-Equal $workers.Count 1 'Expected one failed Gold worker.'
    $failedWorker=$workers[0].metadata.name
    $failedCheckpoint=Sql gold "SELECT count(*) FROM app_meta.gold_refresh_job WHERE job_name='$failedWorker';"
    Require-Equal $failedCheckpoint '0' 'Failed Gold worker unexpectedly saved a checkpoint.'
    $children=(Kube get jobs -l "batch.workbench/gold-job=$failedWorker" -o json | ConvertFrom-Json).items
    Require-Equal $children.Count 0 'Failed Gold worker launched downstream Jobs.'
    Kube logs job/gold-coordinator-fail -c coordinator
    Write-Output 'PASS: failed Gold import left its checkpoint and downstream Jobs absent.'
} catch {
    kubectl @scope get jobs,pods | Out-Host
    kubectl @scope get events --field-selector type=Warning | Out-Host
    throw
} finally {
    kubectl @clusterScope delete namespace $namespace --wait=false | Out-Null
    foreach ($leaf in @('tls.key','tls.crt','settings.json','gold.rendered.json')) {
        $file=Join-Path $scratch $leaf
        if (Test-Path -LiteralPath $file -PathType Leaf) { Remove-Item -LiteralPath $file -Force }
    }
    if (-not (Get-ChildItem -LiteralPath $scratch -Force)) { Remove-Item -LiteralPath $scratch }
}
