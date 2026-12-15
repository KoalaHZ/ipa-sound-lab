import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Script, runInNewContext } from 'node:vm';
const html = readFileSync(new URL('../index.html', import.meta.url),'utf8');
const js = html.split('<script>')[1].split('</script>')[0];
test('inline script compiles',()=>{new Script(js);});
function fixture() {
  const mem=new Map();
  const localStorage={getItem:k=>mem.get(k)??null,setItem:(k,v)=>mem.set(k,v),removeItem:k=>mem.delete(k)};
  const x=runInNewContext(js.split('// SOUND_BACKUP_START')[1].split('// SOUND_BACKUP_END')[0]+
    '\n;({checkedBackup,applyBackup,soundSnapshot})',
    {localStorage, state:{right:3,total:4,best:2},ears:{stats:{alone:{p:[2,1]},word:{}}},accent:'gb',keySound:true,EAR_POOL:['p']});
  return {mem,localStorage,...x};
}
test('reject wrong app, impossible scores and negative ear counts',()=>{
  const f=fixture(), ok=f.soundSnapshot();
  for(const bad of [{app:'other'},{score:{right:7,total:4,best:0}},{ears:{alone:{p:[-2,1]},word:{}}}])
    assert.throws(()=>f.checkedBackup(JSON.stringify({...ok,...bad})));
  f.applyBackup(f.checkedBackup(JSON.stringify(ok)));
  assert.equal(f.mem.get('soundlab.accent'),'gb');
});
test('partial storage failure rolls back',()=>{
  const f=fixture(); f.mem.set('soundlab.v3','original');
  f.localStorage.setItem=(k,v)=>{if(k==='soundlab.accent')throw Error(); f.mem.set(k,v)};
  assert.throws(()=>f.applyBackup(f.soundSnapshot()));
  assert.equal(f.mem.get('soundlab.v3'),'original');
  assert.equal(f.mem.has('soundlab.ears.v2'),false);
});
test('audio failure affects only one round',()=>{
  class Audio { pause(){} play(){} }
  const f=runInNewContext(js.slice(js.indexOf('let audioEl ='),js.indexOf('function partsOf'))+
    ';({playFiles,status:()=>[audioEl,audioBroken,heardRound,audioRound]})',{window:{},Audio,srcFor:x=>x});
  f.playFiles(['a'],()=>{}); f.status()[0].onerror(); assert.equal(f.status()[1],true);
  f.playFiles(['b'],()=>{}); f.status()[0].onended(); assert.equal(f.status()[1],false);
  assert.equal(f.status()[2],f.status()[3]);
});
