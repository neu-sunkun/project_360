import { useCallback, useEffect, useRef, useState } from 'react';

export const CDB_REPORT_TYPE='cdb-history';
export const pendingExport=job=>['queued','running'].includes(job?.status);
export function checkedExport(job){
  if(job?.reportType!==CDB_REPORT_TYPE||!String(job.id||'').match(/^[0-9a-f-]{36}$/i)||!['queued','running','completed','failed'].includes(job.status))throw new Error('Unexpected CDB export response');
  return job;
}
export default function useCdbReportExport(apiClient,initialExportId=null){
  const [job,setJob]=useState(null),[starting,setStarting]=useState(false),[downloading,setDownloading]=useState(false),[cancelling,setCancelling]=useState(false),[error,setError]=useState('');
  const mounted=useRef(false),locked=useRef(false),autoDownload=useRef(null),attempted=useRef(null);
  useEffect(()=>{mounted.current=true;return ()=>{mounted.current=false;};},[]);
  useEffect(()=>{
    if(!initialExportId)return;let active=true;const controller=new AbortController();setStarting(true);setError('');
    apiClient.get(`/exports/${initialExportId}`,{signal:controller.signal}).then(({data})=>{checkedExport(data);if(data.id!==initialExportId)throw new Error('Export identity changed');if(active)setJob(data);}).catch(()=>{if(active)setError('This export has expired or is not available to your account. Preview and export again.');}).finally(()=>{if(active)setStarting(false);});
    return ()=>{active=false;controller.abort();};
  },[apiClient,initialExportId]);
  const download=useCallback(async current=>{
    if(current?.status!=='completed'||current.reportType!==CDB_REPORT_TYPE)return;
    setDownloading(true);setError('');
    try{
      const {data}=await apiClient.get(`/exports/${current.id}/download`,{responseType:'blob'});
      if(!mounted.current)return;
      const url=URL.createObjectURL(data),link=document.createElement('a');link.href=url;link.download=`cdb-history-${current.id}.${current.format==='xlsx'?'xlsx':'csv'}`;document.body.appendChild(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(url),60000);
    }catch{if(mounted.current)setError('The export is ready, but the download failed. Select Download to retry.');}
    finally{if(mounted.current)setDownloading(false);}
  },[apiClient]);
  useEffect(()=>{
    if(!pendingExport(job))return;let active=true,inFlight=false;const controller=new AbortController();
    const timer=setInterval(async()=>{
      if(inFlight)return;inFlight=true;
      try{const {data}=await apiClient.get(`/exports/${job.id}`,{signal:controller.signal});checkedExport(data);if(data.id!==job.id)throw new Error('Export identity changed');if(active){setJob(current=>current?.id===data.id&&pendingExport(current)?data:current);setError('');}}
      catch(failure){if(active){if(failure?.response?.status===404){setJob(null);autoDownload.current=null;setError('This export has expired or is no longer available. Preview and export again.');}else setError('Could not check export progress. Retrying…');}}
      finally{inFlight=false;}
    },3000);
    return ()=>{active=false;controller.abort();clearInterval(timer);};
  },[apiClient,job?.id,job?.status]);
  useEffect(()=>{if(job?.status==='completed'&&autoDownload.current===job.id&&attempted.current!==job.id){attempted.current=job.id;download(job);}},[job,download]);
  const busy=starting||downloading||cancelling||pendingExport(job);
  const start=async parameters=>{
    if(!parameters?.cutoff||busy||locked.current)return;
    if(job?.status==='completed'&&Date.parse(job.expiresAt)>Date.now()){await download(job);return;}
    locked.current=true;setStarting(true);setError('');setJob(null);
    try{const {data}=await apiClient.post('/exports',{reportType:CDB_REPORT_TYPE,parameters},{timeout:60000});checkedExport(data);if(mounted.current){autoDownload.current=data.id;attempted.current=null;setJob(data);}}
    catch(failure){if(mounted.current)setError(failure?.response?.data?.error||'The export request could not be confirmed. Check your exports before retrying if the connection was interrupted.');}
    finally{locked.current=false;if(mounted.current)setStarting(false);}
  };
  const cancel=async()=>{
    if(!pendingExport(job)||cancelling)return;setCancelling(true);
    try{const {data}=await apiClient.post(`/exports/${job.id}/cancel`);checkedExport(data);if(data.id!==job.id)throw new Error('Export identity changed');if(mounted.current){setJob(data);setError('');}}
    catch(failure){if(mounted.current)setError(failure?.response?.data?.error||'The export could not be cancelled.');}
    finally{if(mounted.current)setCancelling(false);}
  };
  const reset=()=>{if(!busy){setJob(null);setError('');autoDownload.current=null;attempted.current=null;}};
  return {job,busy,starting,downloading,cancelling,error,start,cancel,download:()=>download(job),reset};
}
