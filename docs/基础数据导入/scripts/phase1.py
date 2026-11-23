import json, re, sys, collections
import api
from guide import G
S=sys.argv[1]
api.login('admin','dev-admin-2026')
C=api.call
def zh(z,e=None): return {'zh-CN':z,'en-US':e or z}

# 1 参数单位字典
UNITS={'MG_CM2':'mg/cm²','HZ':'Hz','GF':'gf','KGF':'kgf','T':'t','M_S':'m/s','L_MIN':'L/min','MS':'ms','PSI':'psi','KV':'kV','UA':'μA',
       'DEG':'°','PA_M3_S':'Pa·m³/s','MV_H':'mV/h','N_M':'N/m','OHM_CM':'Ω·cm','PPB':'ppb'}
have={v['code'] for v in C('GET','/api/platform/dicts/masterdata.paramUnit/values')}
for i,(k,v) in enumerate(UNITS.items()):
    if k not in have: C('POST','/api/platform/dicts/masterdata.paramUnit/values',{'code':k,'names':zh(v),'sortOrder':100+i,'activate':True})
# 2 计量单位 cm2
if not any(u['code']=='cm2' for u in C('GET','/api/masterdata/uoms/options')):
    C('POST','/api/masterdata/uoms',{'code':'cm2','names':zh('平方厘米','Square centimetre'),'category':'AREA','factor':0.0001,'decimals':2,'activate':True})

# 3 工厂结构
def units(): return {u['code']:u for u in C('GET','/api/masterdata/plant-units')}
def pu(body):
    u=units()
    if body['code'] in u: return u[body['code']]['id']
    return C('POST','/api/masterdata/plant-units',{**body,'activate':True})['id']
site=pu({'kind':'SITE','code':'ACC-FR','name':'ACC 法国工厂','address':'Billy-Berclau / Douvrin, Hauts-de-France, France','remark':'方形铝壳 LFP 电芯（CV13）','sortOrder':1})
AREAS=[('CATH','正极'),('ANOD','负极'),('ASSY','装配'),('FORM','化成分容')]
area={c:pu({'kind':'AREA','code':c,'name':n,'parentId':site,'sortOrder':i}) for i,(c,n) in enumerate(AREAS,1)}
WS=[('WS-ELEC','电极车间'),('WS-ASSY','装配车间'),('WS-FORM','化成车间')]
ws={c:pu({'kind':'WORKSHOP','code':c,'name':n,'parentId':site,'sortOrder':i}) for i,(c,n) in enumerate(WS,1)}
LINES=[('M1-C','M1 正极线','CATH'),('M1-A','M1 负极线','ANOD'),('M1-ASSY','M1 装配线','ASSY'),('M1-FORM','M1 化成分容线','FORM')]
line={c:pu({'kind':'LINE','code':c,'name':n,'parentId':area[a],'lineType':'PRODUCTION','sortOrder':i}) for i,(c,n,a) in enumerate(LINES,1)}

# 4 工序 + 参数 + NG
clean=json.load(open(S+'/clean.json'))
guide=collections.defaultdict(list)
for g in G: guide[g[0]].append(g)
existing={o['code']:o for o in C('GET','/api/masterdata/operations/options')}
CODE_RE=re.compile(r'^[A-Za-z0-9._-]+$')
REPORT={'C-DIE','A-DIE','INJ1','SORT'}
stat=collections.Counter()
for i,o in enumerate(clean['ops'],1):
    if o['code'] in existing: continue
    params=[dict(p) for p in o['params']]
    for (_,use,name,unit,lo,tg,hi,rmk) in guide[o['code']]:
        t='PRODUCT' if use=='STD' else 'SETTING'
        hit=[p for p in params if p['name']==name and p['type']==t]
        if hit:
            hit[0]['unit']=unit; hit[0]['dataType']='NUMBER'; hit[0]['guide']=True
            hit[0]['remark']=re.sub(r'(；)?(原单位：[^；]*|数据类型待确认)','',hit[0]['remark']).strip('；'); stat['guideMatched']+=1
        else:
            params.append({'name':name,'type':t,'mode':'PER_UNIT' if t=='PRODUCT' else None,'dataType':'NUMBER','unit':unit,'decimals':None,
                           'remark':'来自工艺参数作业指导书','guide':True,'manual':t=='PRODUCT'}); stat['guideNew']+=1
    seq=collections.Counter(); P=[]
    for p in params:
        pre={'PRODUCT':'PC','PROCESS':'PP','SETTING':'ST'}[p['type']]; seq[pre]+=1
        special=bool(p.get('guide')) and p['type']=='PRODUCT' and bool(re.search(r'CC|SC',str(next((g[7] for g in guide[o['code']] if g[2]==p['name']),'')))) 
        q={'paramType':p['type'],'code':f'{pre}{seq[pre]:03d}','names':{'zh-CN':p['name'][:100]},'dataType':p['dataType'],'unit':p['unit'],
           'decimals':p['decimals'],'remark':(p.get('remark') or '')[:500] or None}
        if p['type']!='SETTING':
            q['collectMode']=p['mode']; q['source']='MANUAL' if p.get('manual') else 'EQUIPMENT'
            if p['type']=='PRODUCT' and p['mode']=='PER_UNIT' and p.get('guide'): q['judge']=True; q['spc']=True; q['required']=True
            q['special']=special
        P.append(q)
    N=[]; used=set()
    for j,n in enumerate(o['ngs'],1):
        code=str(n['origCode'] or '').strip()
        if not CODE_RE.match(code) or code in used: code=f'{o["code"]}-NG{j:03d}'
        used.add(code)
        d=str(n['definition'] or ''); m=re.search(r'不良项定义:([^;；]*)',d)
        N.append({'code':code,'names':{'zh-CN':n['name'][:100]},'definition':(m.group(1) if m else None),'remark':d[:500] or None})
    body={'code':o['code'],'names':zh(o['zh'],o['en']),'areaId':area[o['area']],'polarity':o['polarity'],'sortOrder':i*10,
          'reportPoint':o['code'] in REPORT,'codingPoint':o['code']=='CODE','params':P,'ngCodes':N,'activate':True,
          'remark':'由采集参数汇总合并：'+'、'.join(r.rstrip('*') for r in o['raw'])}
    C('POST','/api/masterdata/operations',body); stat['ops']+=1; stat['params']+=len(P); stat['ngs']+=len(N)
print(dict(stat))
