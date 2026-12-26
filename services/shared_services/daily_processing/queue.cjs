const {randomUUID}=require('node:crypto');

const namespace='workbench-processing';
const jobs=['gold','rws','cdb','pdpa','client360','mastersearch'];
const successful=['succeeded','warning'];
const active="status IN ('queued','running')";
const id=()=>`run-${randomUUID()}`;
const denied=(status,message)=>Object.assign(new Error(message),{status});
const transaction=async (db,action)=>{
  await db.query('BEGIN');
  try {
    await db.query('SELECT pg_advisory_xact_lock(360,3)');
    const result=await action();
    await db.query('COMMIT');
    return result;
  } catch(error) {
    await db.query('ROLLBACK').catch(()=>{});
    throw error;
  }
};

async function publication(db) {
  const result=await db.query(`SELECT j.job_namespace AS namespace,j.job_name AS name,
      j.source_completed_at::text AS stamp,
      (j.source_completed_at AT TIME ZONE 'Asia/Singapore')::date::text AS date,s.completed_at AS "publishedAt"
    FROM app_meta.gold_refresh_job j JOIN app_meta.source_sync s
      ON s.source='gold' AND s.completed_at=j.source_completed_at AND s.row_counts=j.row_counts
    ORDER BY j.recorded_at DESC,j.job_name LIMIT 1`);
  return result.rows[0] ?? null;
}

async function completed(db,job,stamp) {
  if (!stamp) return false;
  const {rowCount}=await db.query(`SELECT 1 FROM app_meta.processing_run
    WHERE job=$1 AND publication=$2 AND status=ANY($3) AND origin<>'Recovery' LIMIT 1`,[job,stamp,successful]);
  return rowCount>0;
}

async function busy(db) {
  const {rows:[row]}=await db.query(`SELECT EXISTS (SELECT 1 FROM app_meta.processing_run WHERE ${active}) AS busy`);
  return row.busy;
}

async function submit(db,job,{origin,actor,missedRun,publicationStamp,scheduleKey}) {
  return transaction(db,async ()=>{
    if (origin==='Scheduled') {
      const {rows:[prior]}=await db.query(`SELECT id FROM app_meta.processing_run
        WHERE job=$1 AND schedule_key=$2`,[job,scheduleKey]);
      if (prior) return prior;
    }
    if (await busy(db)) throw denied(409,'A daily processing job is already active');
    const required=job==='gold' && origin!=='Recovery'?jobs:[job];
    const ready=await readyWorkers(db);
    if (required.some(mode=>!ready.includes(mode))) throw denied(503,'The required processing workers are unavailable');
    const gold=await publication(db);
    let missedAt=null;
    if (origin==='Recovery') {
      if (!gold || gold.stamp!==publicationStamp) throw denied(409,'The Gold publication changed');
      const {rows:[missed]}=await db.query(`SELECT started_at FROM app_meta.processing_run
        WHERE id=$1 AND job=$2 AND status IN ('failed','interrupted','warning')`,[missedRun,job]);
      if (!missed?.started_at) throw denied(404,'This run is unavailable for recovery');
      missedAt=missed.started_at;
      if ((job==='gold' && gold.publishedAt>=missedAt) || (job==='pdpa' && await completed(db,job,gold.stamp))) {
        throw denied(409,'A later publication or completion already covers this run');
      }
    }
    if (job!=='gold' && !gold) throw denied(409,'A verified Gold publication is required');
    if (job==='pdpa' && !await completed(db,'cdb',gold.stamp)) {
      throw denied(409,'CDB must finish processing the current Gold publication first');
    }
    const {rows:[run]}=await db.query(`INSERT INTO app_meta.processing_run
      (id,job,origin,actor,gold_job,publication,checkpoint,missed_run,missed_at,schedule_key)
      VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10) RETURNING id`,
    [id(),job,origin,actor,gold?.name,gold?.stamp,gold,missedRun,missedAt,scheduleKey]);
    return run;
  });
}

async function claim(db,job) {
  return transaction(db,async ()=>{
    await db.query(`INSERT INTO app_meta.processing_worker(job,seen_at) VALUES ($1,clock_timestamp())
      ON CONFLICT (job) DO UPDATE SET seen_at=excluded.seen_at
      WHERE app_meta.processing_worker.seen_at<excluded.seen_at-interval '15 seconds'`,[job]);
    // The worker holds a per-job session lock. A running row here lost its worker.
    await db.query(`UPDATE app_meta.processing_run SET status='interrupted',finished_at=clock_timestamp(),
        lines=ARRAY['The processing worker stopped before recording a result.']
      WHERE job=$1 AND status='running'`,[job]);
    await db.query(`UPDATE app_meta.processing_run child SET status='failed',finished_at=clock_timestamp(),
        started_at=clock_timestamp(),lines=ARRAY['The prerequisite CDB run failed or was interrupted.']
      FROM app_meta.processing_run parent WHERE child.depends_on=parent.id AND child.job=$1
        AND child.status='queued' AND parent.status IN ('failed','interrupted')`,[job]);
    const {rows:[run]}=await db.query(`UPDATE app_meta.processing_run SET status='running',started_at=clock_timestamp()
      WHERE id=(SELECT child.id FROM app_meta.processing_run child LEFT JOIN app_meta.processing_run parent
        ON parent.id=child.depends_on WHERE child.job=$1 AND child.status='queued'
        AND (child.depends_on IS NULL OR parent.status=ANY($2))
        ORDER BY child.requested_at,child.id LIMIT 1) RETURNING *`,[job,successful]);
    return run;
  });
}

async function finish(db,run,status,lines,children) {
  return transaction(db,async ()=>{
    let gold=run.checkpoint;
    if (run.job==='gold' && successful.includes(status)) {
      gold=await publication(db);
      if (gold?.name!==run.id || gold.namespace!==namespace) throw new Error('Missing Gold checkpoint for this run');
    }
    const result=await db.query(`UPDATE app_meta.processing_run SET status=$2,lines=$3,finished_at=clock_timestamp(),
        gold_job=$4,publication=$5,checkpoint=$6 WHERE id=$1 AND status='running'`,
    [run.id,status,lines,gold?.name,gold?.stamp,gold]);
    if (result.rowCount!==1) throw new Error('Processing run ownership was lost');
    if (run.job!=='gold' || !successful.includes(status) || run.origin==='Recovery') return;
    let cdbRun=null;
    for (const job of children) {
      const child=id();
      if (job==='cdb') cdbRun=child;
      await db.query(`INSERT INTO app_meta.processing_run(id,job,origin,actor,gold_job,publication,checkpoint,depends_on)
        VALUES ($1,$2,'Automatic',$3,$4,$5,$6,$7)`,[child,job,run.actor,run.id,gold.stamp,gold,job==='pdpa'?cdbRun:null]);
    }
  });
}

const historySql=`SELECT id,started_at AS "startedAt",finished_at AS "finishedAt",status,origin,
  requested_at AS "requestedAt",publication,lines FROM app_meta.processing_run`;

async function history(db,job,run) {
  if (run) return (await db.query(`${historySql} WHERE job=$1 AND id=$2`,[job,run])).rows[0] ?? null;
  return (await db.query(`${historySql} WHERE job=$1 ORDER BY requested_at DESC,id DESC LIMIT 8`,[job])).rows;
}

async function snapshot(db) {
  const gold=await publication(db);
  const running=await busy(db);
  const ready=await readyWorkers(db);
  const runs={};
  const metadata=gold?[{id:'gold',available:true,completedAt:gold.publishedAt,publication:gold.publishedAt,
    exactPublication:true,evidence:'Committed Gold checkpoint'}]:[];
  for (const job of jobs.slice(0,4)) {
    runs[job]=await history(db,job);
    if (job==='gold') continue;
    const {rows:[latest]}=await db.query(`SELECT finished_at AS "completedAt",publication
      FROM app_meta.processing_run WHERE job=$1 AND status=ANY($2) AND origin<>'Recovery'
      ORDER BY finished_at DESC LIMIT 1`,[job,successful]);
    metadata.push({id:job,available:true,...latest,evidence:'Completed service run'});
  }
  return {available:true,checkedAt:new Date(),busy:running,checkpoint:gold,runs,metadata,
    readyJobs:ready,goldChainReady:ready.length===jobs.length,
    cdbComplete:await completed(db,'cdb',gold?.stamp),pdpaComplete:await completed(db,'pdpa',gold?.stamp)};
}

async function readyWorkers(db) {
  const {rows}=await db.query("SELECT job FROM app_meta.processing_worker WHERE seen_at>clock_timestamp()-interval '45 seconds'");
  return rows.map(row=>row.job);
}

module.exports={namespace,jobs,denied,submit,claim,finish,snapshot,history};
