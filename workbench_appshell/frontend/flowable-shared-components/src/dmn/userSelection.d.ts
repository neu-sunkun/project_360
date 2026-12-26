import type {DirectoryUser} from '../api/types'
export interface DmnUserSelection {
  entry:{text?:string}
  output:{name:string;get(name:string):unknown}
  modeling:{editCell(entry:unknown,text:string):void}
  rule:number
  trigger:HTMLElement
}
export const dmnUserModdle: Record<string,unknown>
export function createDmnUserModule(onSelect:(selection:DmnUserSelection)=>void,lookupUser:(id:string)=>Promise<DirectoryUser>):Record<string,unknown>
