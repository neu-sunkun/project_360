const BASE='/clients/inhouse-systems/cdb';
export const cdbTypeLabel=type=>({'individual':'Individual','joint':'Joint','corporate':'Corporate','third-party':'Third Party','estate-trustee':'Estate & Trustee','da-sub':'DA Sub Account'}[type]||'Type not confirmed');
export function cdbRecordPath(record){return ['individual','joint','corporate','third-party','estate-trustee','da-sub'].includes(record?.type)&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(record?.id||'')?`${BASE}/${record.type}/record/${record.id}`:null;}
export function cdbCreatePath(account){const id=String(account?.goldAccountId??'');return ['individual','joint','corporate','estate-trustee'].includes(account?.type)&&/^[1-9][0-9]{0,9}$/.test(id)&&Number(id)<=2147483647?`${BASE}/${account.type}/create/${id}`:null;}
export const cdbRiskFlag=value=>value===true?'High':value===false?'Standard':'Not recorded';
