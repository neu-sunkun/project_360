export function createReadOnlyUserNames(isUserId:(id:string)=>boolean,lookupName:(id:string)=>Promise<string|null>):Record<string,unknown>
