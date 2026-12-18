import { enviarAviso } from './fcm.js';

const enc = new TextEncoder();
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const integer = n => Number.isSafeInteger(n) && n >= 0;
const reply = (body, status=200) => Response.json(body, {status, headers:{'cache-control':'no-store','x-content-type-options':'nosniff'}});
const error = (code, status) => reply({error:code}, status);
const sha = async value => new Uint8Array(await crypto.subtle.digest('SHA-256',enc.encode(value)));
const ident = (a,b) => a.reduce((diff, v, i) => diff | (v ^ b[i]),0) === 0;
async function actor(request, env) {
  const m = /^Bearer ([A-Za-z0-9_-]{43,86})$/.exec(request.headers.get('Authorization') || '');
  if (!m || !env.AGENT_TOKEN || !env.PHONE_TOKEN) return null;
  const [provided,agent,phone] = await Promise.all([sha(m[1]),sha(env.AGENT_TOKEN),sha(env.PHONE_TOKEN)]);
  const isAgent=ident(provided,agent), isPhone=ident(provided,phone);
  return isAgent === isPhone ? null : isAgent ? 'agent' : 'phone';
}
async function textLimit(request, max=8192) {
  if (!request.body) return '';
  const reader = request.body.getReader(); let size=0,text=''; const decoder=new TextDecoder('utf-8',{fatal:true});
  while(true){const {done,value}=await reader.read(); if(done)return text+decoder.decode(); size+=value.length;
    if(size>max){await reader.cancel(); throw new Error('large');} text+=decoder.decode(value,{stream:true});}
}
const due = n => integer(n) && n >= 946684800000 && n <= 4102444800000;
const title = s => typeof s==='string' && s.trim().length > 0 && s.length <= 200;
const notes = s => typeof s==='string' && s.length <= 2000;
const noReplay = `NOT EXISTS(SELECT 1 FROM cambios WHERE writer=? AND operation_id=?)`;
const current = `SELECT id,title,due_at AS dueAt,notes,kind,rule,rev,updated_at AS updatedAt,deleted_at AS deletedAt FROM recordatorios WHERE id=?`;
// Un cambio es urgente cuando el recordatorio vence dentro de los proximos 30
// minutos, o vencio hace menos de una hora (un movimiento o un borrado que llega
// tarde). Solo el urgente despierta la app en el momento; el resto espera la
// consulta de cada quince minutos, que es la regla de Toby para no gastar cuota.
const URGENTE_MS = 30 * 60 * 1000;
const URGENTE_TARDE_MS = 60 * 60 * 1000;
const urgenteAhora = (item, ahora) => {
  const due = Number(item && item.dueAt);
  return Number.isFinite(due) && due - ahora <= URGENTE_MS && due >= ahora - URGENTE_TARDE_MS;
};
const numero = v => Number.isFinite(Number(v)) ? Math.trunc(Number(v)) : 0;
const KINDS = ['personal','arbitral','salud','eventos','finanzas'];
const kind = s => typeof s==='string' && KINDS.includes(s) ? s : 'personal';
// La repeticion viaja como RRULE sin prefijo, o 'none'. Solo se aceptan las
// formas que el selector de la app sabe escribir; nada de reglas raras.
const RULE = /^(FREQ=(DAILY|WEEKLY|MONTHLY|YEARLY)(;INTERVAL=[1-9][0-9]{0,2})?(;BYDAY=(MO|TU|WE|TH|FR|SA|SU)(,(MO|TU|WE|TH|FR|SA|SU))*)?(;UNTIL=[0-9]{8}(T[0-9]{6}Z)?)?(;COUNT=[1-9][0-9]{0,3})?)$/;
const rule = s => typeof s==='string' && s.length<=300 && (s==='none' || RULE.test(s));
const ruleOf = s => typeof s==='string' && s!=='none' ? s : 'none';
const applied = `SELECT seq,request_hash,snapshot FROM cambios WHERE writer=? AND operation_id=?`;
async function handle(req,env) {
  const url=new URL(req.url), path=url.pathname;
  if (req.method==='GET' && path==='/health') return reply({ok:true});
  const who=await actor(req,env);
  if (!who) return error('unauthorized',401);
  // El telefono apunta su token al arrancar. Sirve para poder mandarle un aviso directo
  // al aparato, que es la unica forma de saber si el problema es el tema o el telefono.
  if (req.method==='POST' && path==='/token') {
    let cuerpo; try { cuerpo = JSON.parse(await textLimit(req,4096)); } catch { return error('invalid_json',400); }
    const valor = typeof cuerpo?.token === 'string' ? cuerpo.token.trim() : '';
    if (valor.length < 40 || valor.length > 4096) return error('invalid_token',400);
    const ahora = Date.now();
    await env.DB.prepare('CREATE TABLE IF NOT EXISTS dispositivos(id TEXT PRIMARY KEY, token TEXT NOT NULL, actualizado INTEGER NOT NULL)').run();
    await env.DB.prepare('INSERT INTO dispositivos(id,token,actualizado) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET token=excluded.token, actualizado=excluded.actualizado')
      .bind(who, valor, ahora).run();
    return reply({ok:true, guardado:true});
  }
  // Prueba del aviso: manda un mensaje y dice si salio. Con token en el cuerpo va directo
  // al aparato; sin token, al tema. No crea ni toca ningun recordatorio.
  if (req.method==='POST' && path==='/aviso') {
    let cuerpo = {}; try { cuerpo = JSON.parse(await textLimit(req,4096)) || {}; } catch {}
    const token = typeof cuerpo?.token === 'string' ? cuerpo.token.trim() : '';
    const salida = await enviarAviso(env,{tema:'recordatorios',token: token || undefined,datos:{prueba:'1'}});
    return reply(salida);
  }
  // El telefono reporta aqui: la ultima pasada de consulta ('pasada') y cada aviso
  // urgente que aplico (una fila por recordatorio). Con eso una prueba comprueba de
  // punta a punta sin mirar el telefono: si no hay fila, el aviso no llego o no se
  // aplico, y el dato de la alarma dice a que hora quedo programada.
  if (req.method==='POST' && path==='/aplicado') {
    let cuerpo; try { cuerpo = JSON.parse(await textLimit(req,4096)); } catch { return error('invalid_json',400); }
    if(!cuerpo || Object.getPrototypeOf(cuerpo)!==Object.prototype) return error('invalid_json',400);
    const id = String(cuerpo.id ?? '').trim().slice(0,64) || 'pasada';
    const origen = String(cuerpo.origen ?? 'pasada').trim().slice(0,20) || 'pasada';
    await env.DB.prepare('CREATE TABLE IF NOT EXISTS aplicados(id TEXT PRIMARY KEY, origen TEXT NOT NULL, seq INTEGER NOT NULL DEFAULT 0, due_at INTEGER NOT NULL DEFAULT 0, alarma INTEGER NOT NULL DEFAULT 0, cursor INTEGER NOT NULL DEFAULT 0, aplicado INTEGER NOT NULL DEFAULT 1, cuando INTEGER NOT NULL)').run();
    await env.DB.prepare('INSERT INTO aplicados(id,origen,seq,due_at,alarma,cursor,aplicado,cuando) VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET origen=excluded.origen,seq=excluded.seq,due_at=excluded.due_at,alarma=excluded.alarma,cursor=excluded.cursor,aplicado=excluded.aplicado,cuando=excluded.cuando')
      .bind(id, origen, numero(cuerpo.seq), numero(cuerpo.dueAt), numero(cuerpo.alarma), numero(cuerpo.cursor), cuerpo.aplicado === false ? 0 : 1, Date.now()).run();
    return reply({ok:true, guardado:true});
  }
  if (req.method==='GET' && path==='/aplicado') {
    const {results}=await env.DB.prepare('SELECT id,origen,seq,due_at AS dueAt,alarma,cursor,aplicado,cuando FROM aplicados ORDER BY cuando DESC LIMIT 20').all();
    return reply({aplicados:results});
  }
  const isList=path==='/recordatorios';
  const target=/^\/recordatorios\/([a-f0-9-]{36})$/.exec(path)?.[1];
  if (isList && req.method==='GET') {
    const raw=url.searchParams.get('desde') ?? '0'; const cursor=Number(raw);
    if (!/^\d+$/.test(raw) || !integer(cursor)) return error('invalid_cursor',400);
    const {results}=await env.DB.prepare('SELECT seq,snapshot FROM cambios WHERE seq>? ORDER BY seq LIMIT 101').bind(cursor).all();
    const page=results.slice(0,100);
    return reply({cambios:page.map(x=>({seq:x.seq,item:JSON.parse(x.snapshot)})),cursor:page.at(-1)?.seq ?? cursor,hayMas:results.length>100});
  }
  const create=isList && req.method==='POST'; const edit=target&&req.method==='PATCH'; const del=target&&req.method==='DELETE';
  if (!(create || edit || del) || (target && !uuid.test(target))) return error('not_found',404);
  const op=req.headers.get('Idempotency-Key') || '';
  if(!uuid.test(op)) return error('invalid_idempotency_key',400);
  let v; try { v=JSON.parse(await textLimit(req)); if(!v||Object.getPrototypeOf(v)!==Object.prototype)throw Error(); } catch {return error('invalid_json',400);}
  const id=create?v.id:target; const fields=Object.keys(v);
  const validKeys=create?['id','title','dueAt','notes','kind','rule']:edit?['rev','title','dueAt','notes','kind','rule']:['rev'];
  if(!uuid.test(id??'') || fields.some(k=>!validKeys.includes(k))) return error('invalid_fields',400);
  if((create||'title'in v)&&!title(v.title) || (create||'dueAt'in v)&&!due(v.dueAt) || ('notes'in v&&!notes(v.notes)) || ('rule'in v&&!rule(v.rule))) return error('invalid_fields',400);
  if(!create&&(!integer(v.rev)||v.rev<1)||edit&&fields.length<2) return error('invalid_revision_or_empty_change',400);
  const hash=Array.from(await sha(JSON.stringify([req.method,id,...validKeys.map(k=>v[k]??null)])),b=>b.toString(16).padStart(2,'0')).join('');
  const at=Date.now(); let mutation;
  // La hora que tenia antes: mover algo que iba a sonar en los proximos treinta
  // minutos es urgente aunque la hora nueva quede lejos, porque si no el telefono
  // se queda con la alarma vieja y suena de mas.
  let antes = null;
  if(!create){ try { antes = await env.DB.prepare('SELECT due_at AS dueAt FROM recordatorios WHERE id=?').bind(id).first(); } catch(e){ antes = null; } }
  if(create) mutation=env.DB.prepare(`INSERT OR IGNORE INTO recordatorios(id,title,due_at,notes,kind,rule,rev,updated_at,writer,operation_id,request_hash) SELECT ?,?,?,?,?,?,1,?,?,?,? WHERE ${noReplay}`).bind(id,v.title.trim(),v.dueAt,v.notes??'',kind(v.kind),ruleOf(v.rule),at,who,op,hash,who,op);
  else if(edit) mutation=env.DB.prepare(`UPDATE recordatorios SET title=COALESCE(?,title),due_at=COALESCE(?,due_at),notes=COALESCE(?,notes),kind=COALESCE(?,kind),rule=COALESCE(?,rule),rev=rev+1,updated_at=?,writer=?,operation_id=?,request_hash=? WHERE id=? AND rev=? AND deleted_at IS NULL AND ${noReplay}`).bind(v.title?.trim()??null,v.dueAt??null,v.notes??null,'kind' in v?kind(v.kind):null,'rule' in v?ruleOf(v.rule):null,at,who,op,hash,id,v.rev,who,op);
  else mutation=env.DB.prepare(`UPDATE recordatorios SET rev=rev+1,updated_at=?,deleted_at=?,writer=?,operation_id=?,request_hash=? WHERE id=? AND rev=? AND deleted_at IS NULL AND ${noReplay}`).bind(at,at,who,op,hash,id,v.rev,who,op);
  const [,a,b]=await env.DB.batch([mutation,env.DB.prepare(applied).bind(who,op),env.DB.prepare(current).bind(id)]);
  const ack=a.results[0];
  if(ack){
    if(ack.request_hash!==hash) return error('idempotency_key_already_used',409);
    // El aviso al telefono: dice solo que hay cambios, la app hace su bajada y programa
    // su alarma. Nunca puede tumbar la respuesta; si falla, el telefono igual consulta
    // en la pasada de cada quince minutos.
    const item = JSON.parse(ack.snapshot);
    const urgente = urgenteAhora(item, at) || urgenteAhora(antes, at);
    let aviso = { ok:false, error:'no_intentado' };
    try {
      // `urgente` viaja en el mensaje: la app solo aplica en el momento lo urgente;
      // lo demas espera su consulta de cada quince minutos.
      aviso = await enviarAviso(env,{tema:'recordatorios',datos:{
        cambio:'1', seq:String(ack.seq), urgente:urgente?'1':'0',
        id:String(item.id||''), dueAt:String(item.dueAt||0),
      }});
      if(!aviso.ok) console.warn('aviso no enviado: '+aviso.error);
    } catch(e){ aviso = { ok:false, error:'excepcion' }; console.warn('aviso fallo'); }
    // El aviso y la urgencia van tambien en la respuesta para poder comprobarlos en una prueba en vivo.
    return reply({seq:ack.seq,item,urgente,aviso},create?201:200);
  }
  if(!b.results[0]) return error('not_found',404);
  return reply({error:'conflict',current:b.results[0]},409);
}
export default {async fetch(req,env){ try { return await handle(req,env); } catch {return error('temporarily_unavailable',503);} }};
