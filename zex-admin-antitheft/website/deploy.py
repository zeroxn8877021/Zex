#!/usr/bin/env python3
"""Deploy Zex Admin Anti-Theft to Cloudflare Pages + D1. Secrets kabhi print nahi hote.
SESSION_SECRET pehli baar generate hokar .secrets.json (chmod 600, gitignored) mein rehta hai."""
import base64, json, os, sys, secrets, subprocess, tempfile, shutil, hashlib

HERE = os.path.dirname(os.path.abspath(__file__))
SECRET_FILE = os.path.join(HERE, ".secrets.json")
NAMES = ["zex-admin-antitheft", "zex-admin-antitheft-app", "zex-antitheft"]

def session_secret():
    if os.path.exists(SECRET_FILE):
        return json.load(open(SECRET_FILE))["session_secret"]
    s = secrets.token_hex(32)
    json.dump({"session_secret": s}, open(SECRET_FILE, "w"))
    os.chmod(SECRET_FILE, 0o600)
    return s

def asset_hash(content, ext):
    try:
        import sys; sys.path.insert(0, "/tmp/pylibs")
        import blake3
        return blake3.blake3((base64.b64encode(content.encode()).decode() + ext).encode()).hexdigest()[:32]
    except ImportError:
        return hashlib.md5(content.encode()).hexdigest()

def cf(code):
    p = subprocess.run(["/opt/hatch/bin/cloudflare", "execute", "--arguments-json",
                        json.dumps({"code": code})], capture_output=True, text=True)
    if p.returncode != 0:
        raise SystemExit("cloudflare execute fail: " + (p.stderr or p.stdout)[-500:])
    try:
        return json.loads(json.loads(p.stdout)["content"][0]["text"])
    except Exception:
        raise SystemExit("unexpected cloudflare output: " + p.stdout[-800:])

def main():
    secret = session_secret()
    setup = cf("""
async () => {
  const NAMES = %s, SECRET = %s;
  const SCHEMA = [
    "CREATE TABLE IF NOT EXISTS devices(deviceId TEXT PRIMARY KEY, deviceName TEXT, ownerPasswordSalt TEXT, ownerPasswordHash TEXT, deviceSecretSalt TEXT, deviceSecretHash TEXT, activationCodeSalt TEXT, activationCodeHash TEXT, activated INTEGER DEFAULT 0, createdAt INTEGER, lastSeen INTEGER, lastLat REAL, lastLng REAL, lastAccuracy REAL, lastLocTs INTEGER, battery INTEGER, sim TEXT, loginFails INTEGER DEFAULT 0, loginLockedUntil INTEGER DEFAULT 0, activationFails INTEGER DEFAULT 0, activationLockedUntil INTEGER DEFAULT 0, mobileHash TEXT, mobileLast4 TEXT)",
    "CREATE TABLE IF NOT EXISTS commands(id TEXT PRIMARY KEY, deviceId TEXT, type TEXT, message TEXT, ts INTEGER, status TEXT)",
    "CREATE TABLE IF NOT EXISTS events(id INTEGER PRIMARY KEY AUTOINCREMENT, deviceId TEXT, type TEXT, message TEXT, ts INTEGER, lat REAL, lng REAL, accuracy REAL, battery INTEGER, sim TEXT, photo INTEGER DEFAULT 0)",
    "CREATE TABLE IF NOT EXISTS photos(id INTEGER PRIMARY KEY AUTOINCREMENT, deviceId TEXT, ts INTEGER, dataUrl TEXT)",
    "CREATE TABLE IF NOT EXISTS apk_chunks(idx INTEGER PRIMARY KEY, data TEXT)",
    "CREATE INDEX IF NOT EXISTS idx_cmd_dev ON commands(deviceId,status)",
    "CREATE INDEX IF NOT EXISTS idx_ev_dev ON events(deviceId,id)",
    "CREATE INDEX IF NOT EXISTS idx_ph_dev ON photos(deviceId,id)"
  ];
  let dbs = (await cloudflare.request({method:"GET", path:`/accounts/${accountId}/d1/database`})).result;
  let db = dbs.find(d => d.name === "zex-admin-antitheft-db");
  if (!db) db = (await cloudflare.request({method:"POST", path:`/accounts/${accountId}/d1/database`, body:{name:"zex-admin-antitheft-db"}})).result;
  for (const sql of SCHEMA)
    await cloudflare.request({method:"POST", path:`/accounts/${accountId}/d1/database/${db.uuid}/query`, body:{sql}});
  // Migrations for existing DB (ignore "duplicate column" errors)
  for (const sql of ["ALTER TABLE devices ADD COLUMN mobileHash TEXT",
                     "ALTER TABLE devices ADD COLUMN mobileLast4 TEXT",
                     "CREATE UNIQUE INDEX IF NOT EXISTS idx_dev_mobile ON devices(mobileHash) WHERE mobileHash IS NOT NULL"]) {
    try { await cloudflare.request({method:"POST", path:`/accounts/${accountId}/d1/database/${db.uuid}/query`, body:{sql}}); } catch(e) {}
  }
  const cfg = { production_branch:"main", deployment_configs:{
    production:{ d1_databases:{ DB:{ id: db.uuid } },
      env_vars:{ SESSION_SECRET:{ type:"secret_text", value: SECRET } }, compatibility_date:"2025-01-01" },
    preview:{ d1_databases:{ DB:{ id: db.uuid } },
      env_vars:{ SESSION_SECRET:{ type:"secret_text", value: SECRET } }, compatibility_date:"2025-01-01" } } };
  const projects = (await cloudflare.request({method:"GET", path:`/accounts/${accountId}/pages/projects`})).result;
  const errors = [];
  for (const name of NAMES) {
    if (projects.find(p => p.name === name)) {
      const r = await cloudflare.request({method:"PATCH", path:`/accounts/${accountId}/pages/projects/${name}`, body:cfg});
      return {name, subdomain:r.result.subdomain, existed:true, db:db.uuid, errors};
    }
    try {
      const r = await cloudflare.request({method:"POST", path:`/accounts/${accountId}/pages/projects`, body:{name, ...cfg}});
      return {name, subdomain:r.result.subdomain, existed:false, db:db.uuid, errors};
    } catch(e) { errors.push(name + ": " + String(e?.message||e).slice(0,160)); }
  }
  return {name:null, errors};
}
""" % (json.dumps(NAMES), json.dumps(secret)))
    print("setup:", json.dumps(setup))
    if not setup.get("name"):
        raise SystemExit("Pages project create nahi hua: " + json.dumps(setup.get("errors")))
    name = setup["name"]

    tmp = tempfile.mkdtemp(prefix="zex-antitheft-pages-")
    os.makedirs(os.path.join(tmp, "functions"))
    shutil.copy(os.path.join(HERE, "worker.js"), os.path.join(tmp, "worker-core.js"))
    open(os.path.join(tmp, "functions", "[[path]].js"), "w").write(
        'import worker from "../worker-core.js";\n'
        'export async function onRequest(context){ return worker.fetch(context.request, context.env); }\n')
    subprocess.run(["npx", "-y", "wrangler@4", "pages", "functions", "build", "--outdir", "dist"],
                   cwd=tmp, check=True, capture_output=True, text=True)
    code = open(os.path.join(tmp, "dist", "index.js")).read()
    html = "<h1>Zex Admin Anti-Theft</h1>"
    h = asset_hash(html, "html")
    # Host the APK in D1 as base64 chunks; worker.js serves it at APK_PATH.
    # (Embedding it in the deploy call exceeds the CLI argument-size limit.)
    apk_path = os.path.expanduser("~/workspace/your_files/zex/zex-admin-antitheft-v2.2.apk")
    if not os.path.exists(apk_path):
        raise SystemExit("APK nahi mila: " + apk_path)
    apk_bytes = open(apk_path, "rb").read()
    apk_b64 = base64.b64encode(apk_bytes).decode()
    print("apk:", len(apk_bytes), "bytes sha256", hashlib.sha256(apk_bytes).hexdigest())
    chunks = [apk_b64[i:i+50000] for i in range(0, len(apk_b64), 50000)]
    cf("""
async () => {
  const DB=%s;
  await cloudflare.request({method:"POST",path:`/accounts/${accountId}/d1/database/${DB}/query`,body:{sql:"DELETE FROM apk_chunks"}});
  return {ok:true};
}
""" % json.dumps(setup["db"]))
    for i, chunk in enumerate(chunks):
        r = cf("""
async () => {
  const DB=%s, IDX=%d, DATA=%s;
  await cloudflare.request({method:"POST",path:`/accounts/${accountId}/d1/database/${DB}/query`,
    body:{sql:"INSERT INTO apk_chunks(idx,data) VALUES(?,?)", params:[IDX, DATA]}});
  return {ok:true, idx:IDX, len:DATA.length};
}
""" % (json.dumps(setup["db"]), i, json.dumps(chunk)))
        print("apk chunk:", json.dumps(r))
    dep = cf("""
async () => {
  const CODE=%s, HTML=%s, HASH=%s, NAME=%s;
  const inner=new FormData();
  inner.append("metadata", JSON.stringify({main_module:"index.js",compatibility_date:"2025-01-01"}));
  inner.append("index.js", new Blob([CODE],{type:"application/javascript+module"}), "index.js");
  const bundle=await new Response(inner).blob();
  const form=new FormData();
  form.append("manifest", JSON.stringify({"/index.html":HASH}));
  form.append(HASH, new Blob([HTML],{type:"text/html"}), "index.html");
  form.append("_worker.bundle", bundle, "_worker.bundle");
  form.append("_routes.json", new Blob([JSON.stringify({version:1,include:["/*"],exclude:[]})],{type:"application/json"}), "_routes.json");
  form.append("branch","main");
  const r=await cloudflare.request({method:"POST",path:`/accounts/${accountId}/pages/projects/${NAME}/deployments`,body:form});
  return {ok:true,id:r.result.id,url:r.result.url,stage:r.result.latest_stage?.name,status:r.result.latest_stage?.status};
}
""" % (json.dumps(code), json.dumps(html), json.dumps(h), json.dumps(name)))
    print("deploy:", json.dumps(dep))
    print("Live: https://%s.pages.dev" % name)

if __name__ == "__main__":
    main()
