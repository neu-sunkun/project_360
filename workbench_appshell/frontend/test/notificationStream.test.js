import test from 'node:test';
import assert from 'node:assert/strict';
import { readNotificationEvents, followNotifications } from '../src/notifications/stream.js';
const encoder = new TextEncoder();
const stream = chunks => new ReadableStream({ start(controller) { for (const chunk of chunks) controller.enqueue(chunk); controller.close(); } });

test('SSE handles split UTF-8, CRLF, comments and complete frames without replaying partial data', async () => {
  const bytes = encoder.encode(': heartbeat\r\nid: one\r\nevent: notifications\r\ndata: {"unreadCount":1,"items":["审批"]}\r\n\r\n');
  const events=[];
  await readNotificationEvents(stream(Array.from(bytes,byte=>Uint8Array.of(byte))),value=>events.push(value),new AbortController().signal);
  assert.deepEqual(events,[{event:'notifications',id:'one',data:{unreadCount:1,items:['审批']}}]);
});

test('SSE stops and cancels its reader when the component/account closes', async () => {
  const controller=new AbortController(); let cancelled=false;
  const input=new ReadableStream({ start(source) { source.enqueue(encoder.encode('event: notifications\ndata: {"items":[],"unreadCount":0}\n\n')); }, cancel(){cancelled=true;} });
  await readNotificationEvents(input,()=>controller.abort(),controller.signal);
  assert.equal(cancelled,true);
});

test('authenticated stream uses the host client and aborts without another connection', async () => {
  const controller=new AbortController(); const requests=[];
  const api={get:async(path,config)=>{
    requests.push([path,config]);
    return {headers:{'content-type':'text/event-stream'},data:stream([encoder.encode('id: state\nevent: notifications\ndata: {"items":[],"unreadCount":2}\n\n')])};
  }};
  await followNotifications(api,{signal:controller.signal,onSummary:value=>{assert.equal(value.unreadCount,2);controller.abort();}});
  assert.equal(requests.length,1); assert.equal(requests[0][0],'/notifications/stream');
  assert.equal(requests[0][1].adapter,'fetch'); assert.equal(requests[0][1].responseType,'stream');
  assert.equal(requests[0][1].signal,controller.signal);
});

test('a rejected session ends streaming rather than retrying authentication in the background', async () => {
  let expired=0, requests=0;
  const api={get:async()=>{requests++;throw {response:{status:401}};}};
  await followNotifications(api,{signal:new AbortController().signal,onSummary:()=>assert.fail(),onAuthExpired:()=>expired++});
  assert.equal(requests,1); assert.equal(expired,1);
});
