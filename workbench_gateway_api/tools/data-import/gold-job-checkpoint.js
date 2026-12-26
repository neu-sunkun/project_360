// Optional EKS orchestration metadata. Local/manual imports do not use it.
function jobIdentity(env = process.env) {
  const namespace = env.GOLD_REFRESH_JOB_NAMESPACE;
  const name = env.GOLD_REFRESH_JOB_NAME;
  if (!namespace && !name) return null;
  if (![namespace, name].every(value => typeof value === 'string' && value.length <= 63 &&
    /^[a-z0-9]([-a-z0-9]*[a-z0-9])?$/.test(value))) throw new Error('Invalid gold job identity');
  return { namespace, name };
}

async function readCheckpoint(db, job) {
  if (!job) return null;
  const result = await db.query(`SELECT j.stage, j.rws_batch_id, j.rws_status,
      j.source_completed_at::text AS source_completed_at,
      (j.source_completed_at AT TIME ZONE 'Asia/Singapore')::date::text AS publication_date,
      j.row_counts,
      (s.completed_at=j.source_completed_at AND s.row_counts=j.row_counts) AS is_current
    FROM app_meta.gold_refresh_job j
    LEFT JOIN app_meta.source_sync s ON s.source='gold'
    WHERE j.job_namespace=$1 AND j.job_name=$2`, [job.namespace, job.name]);
  return result.rows[0] || null;
}

async function publishCheckpoint(db, job) {
  if (!job) return;
  // Called inside the gold publication transaction, after source_sync's delta
  // trigger. Publication and checkpoint either both commit or both roll back.
  const result = await db.query(`INSERT INTO app_meta.gold_refresh_job
      (job_namespace,job_name,source_completed_at,row_counts)
    SELECT $1,$2,completed_at,row_counts FROM app_meta.source_sync WHERE source='gold'`,
  [job.namespace, job.name]);
  if (result.rowCount !== 1) throw new Error('Gold publication metadata is required');
}

module.exports = { jobIdentity, readCheckpoint, publishCheckpoint };
