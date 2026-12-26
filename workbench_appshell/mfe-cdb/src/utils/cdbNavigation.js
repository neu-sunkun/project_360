const BASE='/clients/inhouse-systems/cdb';
const TYPES=['individual','joint','corporate','third-party','estate-trustee','da-sub'];
const UUID=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export function cdbEntry(pathname){
  const path=String(pathname||BASE).split(/[?#]/)[0].replace(/\/$/,''),parts=path.slice(BASE.length).split('/').filter(Boolean);
  const empty={type:TYPES.includes(parts[0])?parts[0]:'individual',tab:'Accounts',id:null,goldAccountId:null};
  if(path===BASE||path.startsWith(BASE+'/')&&parts.length===1&&TYPES.includes(parts[0]))return empty;
  if(path.startsWith(BASE+'/')&&parts.length===4&&TYPES.includes(parts[0])&&parts[1]==='reports'&&parts[2]==='exports'&&UUID.test(parts[3]))return {...empty,tab:'Reports',exportId:parts[3]};
  if(path.startsWith(BASE+'/')&&parts.length===3&&TYPES.includes(parts[0])){
    if(parts[1]==='record'&&UUID.test(parts[2]))return {...empty,id:parts[2]};
    if(parts[1]==='create'&&parts[0]!=='da-sub'&&/^[1-9][0-9]{0,9}$/.test(parts[2])&&Number(parts[2])<=2147483647)return {...empty,tab:'Create',goldAccountId:Number(parts[2])};
  }
  return {...empty,error:'This CDB link is invalid. Select an account type and find the record in Account List.'};
}
