import json, urllib.request, urllib.error, http.cookiejar, urllib.parse
BASE='http://localhost:8080'
cj=http.cookiejar.CookieJar()
op=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
def xsrf():
    for c in cj:
        if c.name=='XSRF-TOKEN': return c.value
def call(method, path, body=None, params=None):
    url=BASE+path+('?'+urllib.parse.urlencode(params, doseq=True) if params else '')
    data=json.dumps(body).encode() if body is not None else None
    req=urllib.request.Request(url, data=data, method=method)
    req.add_header('Content-Type','application/json'); req.add_header('Accept-Language','zh-CN')
    t=xsrf()
    if t: req.add_header('X-XSRF-TOKEN', t)
    try:
        with op.open(req) as r:
            s=r.read().decode(); return json.loads(s) if s else None
    except urllib.error.HTTPError as e:
        raise RuntimeError(f'{method} {path} -> {e.code} {e.read().decode()[:800]}')
def login(u,p):
    try: call('GET','/api/auth/me')
    except RuntimeError: pass
    return call('POST','/api/auth/login',{'username':u,'password':p})
