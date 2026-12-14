// Test-only network boundary for this computer. The bridge and mock stdio
// adapter are unmodified. Keep every connection in this JS process.
import { EventEmitter } from 'node:events'
import http from 'node:http'
import crypto from 'node:crypto'
import { pathToFileURL } from 'node:url'
import { join,resolve,basename } from 'node:path'
import fs from 'node:fs'

async function makeFixture(root) {
  const {startBridgeServer} = await import(pathToFileURL(join(root,'bridge/server.mjs')))
  const listen = http.Server.prototype.listen
  const address = http.Server.prototype.address
  let bridge
  try {
    http.Server.prototype.listen = function(port,host,ready){ queueMicrotask(ready); return this }
    http.Server.prototype.address = () => ({address:"127.0.0.1",port:61619})
    bridge = await startBridgeServer({persistState:false, previewHome:process.env.HERDR_APP_HOME})
  } finally {
    http.Server.prototype.listen = listen
    http.Server.prototype.address = address
  }
  const {info,server} = bridge
  const check = (val,ws=false) => {
    const url = new URL(val)
    if (url.protocol !== (ws ? 'ws:' : 'http:') || url.host!=='127.0.0.1:'+info.port) throw Error('Unexpected request')
    return url.pathname+url.search
  }
  async function localFetch(url,{method='GET',headers={},body}={}) {
    return await new Promise((resolve,reject) => {
      const req=Object.assign(new EventEmitter(),{method,url:check(url),headers:Object.fromEntries(new Headers(headers)),setEncoding:()=>{}})
      const res=Object.assign(new EventEmitter(),{
        writeHead(status,headers){this.status=status;this.headers=headers},
        end(data){this.writableEnded=true;this.writableFinished=true;resolve(new Response(data,{status:this.status,headers:this.headers}));this.emit('finish');this.emit('close')},
      })
      if(!server.emit('request',req,res))reject(Error('missing route'))
      if(body)req.emit('data',body)
      req.emit('end')
    })
  }
  class LocalWs extends EventTarget {
    static OPEN = 1
    readyState=0
    constructor(url){
      super()
      const req={url:check(url,true),headers:{'sec-websocket-key':crypto.randomBytes(16).toString('base64')}}
      const dispatch=(name,data)=>{queueMicrotask(()=>{this.dispatchEvent(data);this['on'+name]?.(data)})}
      const close=()=>{if(this.readyState===3)return;this.readyState=3;dispatch('close',new Event('close'));this.socket.destroyed=true;this.socket.emit('close')}
      this.socket=Object.assign(new EventEmitter(),{writable:true,writableLength:0,destroyed:false,
        setNoDelay:()=>{},destroy:close,destroySoon:close,write:(data,cb)=>{
          if(typeof data==='string'){
            if(data.startsWith('HTTP/1.1 101')){this.readyState=1;dispatch('open',new Event('open'))}
            else dispatch('error',new Event('error'))
            return true
          }
          const type=data[0]&15
          if(type===1)dispatch('message',new MessageEvent('message',{data:data.subarray(data[1]<126?2:data[1]===126?4:10).toString()}))
          if(type===9)this.socket.emit('data',Buffer.from([0x8a,0]))
          if(type===8)close()
          if(cb)cb()
          return true
        }})
      queueMicrotask(()=>server.emit('upgrade',req,this.socket,Buffer.alloc(0)))
    }
    send(text){
      if(this.readyState!==1)throw Error('not ready')
      const body=Buffer.from(text)
      const n=body.length
      const header=Buffer.alloc(n<126?2:n<65536?4:10)
      header[0]=0x81; header[1]=0x80 | (n<126?n:n<65536?126:127)
      if(header.length===4)header.writeUInt16BE(n,2)
      if(header.length===10)header.writeBigUInt64BE(BigInt(n),2)
      const mask=crypto.randomBytes(4)
      for(let i=0;i<n;++i)body[i]^=mask[i%4]
      this.socket.emit('data',Buffer.concat([header,mask,body]))
    }
    close(){this.socket.destroy()}
  }
  return {...bridge,localFetch,LocalWs}
}
// Preloaded in the test child only. The production client runs unchanged.
delete process.env.NODE_OPTIONS
const home = process.env.HOME
const root = resolve(process.env.HERDR_ACP_ROOT)
if (!basename(home).startsWith('acp-bridge-test-') || process.env.ACP_TEST_HOME !== home) {
  throw Error('A fresh test home is required')
}
const bin = join(home, '.local/bin')
const app = process.env.HERDR_APP_HOME = join(home, '.config/herdr-app')
fs.mkdirSync(bin, {recursive:true})
fs.mkdirSync(join(app, 'mods'), {recursive:true})
fs.mkdirSync(join(home,'.config/herdr-acp'), {recursive:true})
fs.symlinkSync(join(root,'mods/acp-chat'), join(app,'mods/acp-chat'), 'dir')
for (const name of ['herdr-acp-bridge','herdr-acp']) {
  fs.writeFileSync(join(bin,name), '#!/bin/sh\n[ "$1" = "ensure" ] && printf "%s\\n" "$ACP_FIXTURE_INFO"\n', {mode:0o700})
}
const customAgents = ['sample','config','history','long','failNew','failLoad','steering'].map(id => ({
  id, name:id==='sample'?'Demo':id, command:process.execPath, args:[join(root,'tests/mock-acp-agent.mjs'),id]
}))
fs.writeFileSync(join(home,'.config/herdr-acp/config.json'), JSON.stringify({customAgents}))
fs.writeFileSync(join(app,'shared.json'), JSON.stringify({'acp-chat.settings':{
  defaultAgent:'sample', agents:{claude:false,codex:false},
  preferredModels:{config:{id:'model-12'},sample:{id:'retired-model'}}
}}))
const bridge = await makeFixture(root)
process.env.ACP_FIXTURE_INFO = JSON.stringify({...bridge.info, remotePanes:false})
globalThis.fetch = bridge.localFetch
globalThis.WebSocket = bridge.LocalWs
process.once('exit', () => bridge.shutdown())
