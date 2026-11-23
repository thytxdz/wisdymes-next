import api, collections
api.login('admin','dev-admin-2026'); C=api.call
def zh(z,e=None): return {'zh-CN':z,'en-US':e or z}
U={u['code']:u for u in C('GET','/api/masterdata/plant-units')}
OP={o['code']:o['id'] for o in C('GET','/api/masterdata/operations/options')}
# ---- 设备供应商
SUP=[('HANXIN','浙江汉信','Zhejiang Hanxin'),('LIQI','理奇','Liqi'),('HAONENG','浩能','Haoneng'),('OPT','奥普特','OPT Machine Vision'),('SHUANGYUAN','双元','Shuangyuan'),
     ('HYMSON','海目星','Hymson'),('LEAD','先导','Lead Intelligent'),('ZHENGYE','正业','Zhengye'),('UWLASER','联赢','United Winners Laser'),('ZHUOYU','卓誉','Zhuoyu'),
     ('TENGDA','腾达','Tengda'),('JINTIAN','今天国际','Jintian International'),('CHAOYE','超业','Chaoye'),('HYNN','恒翼能','Hengyineng')]
def page(path, **p):
    r=C('GET',path,params={'size':500,**p}); return r['items'] if isinstance(r,dict) else r
have={s['code']:s['id'] for s in page('/api/masterdata/suppliers')}
for code,n,e in SUP:
    if code not in have:
        have[code]=C('POST','/api/masterdata/suppliers',{'code':code,'name':n+'（设备）' if False else n,'shortName':n,'country':'CN','supplierTypes':['EQUIPMENT'],'activate':True,'remark':e})['id']
sup=have
# ---- 设备型号
M=[('HX-MIX','浙江汉信 正极匀浆系统','HANXIN',['C-GLUE','C-CERA','C-MIX'],'PRODUCTION'),
   ('LQ-MIX','理奇 负极匀浆系统','LIQI',['A-GLUE','A-MIX'],'PRODUCTION'),
   ('HN-COAT','浩能 涂布机','HAONENG',['C-COAT','A-COAT'],'PRODUCTION'),
   ('OPT-CCD','奥普特 涂布CCD','OPT',['C-COAT','A-COAT'],'INSPECTION'),
   ('SY-AWG','双元 面密度仪','SHUANGYUAN',['C-COAT','A-COAT'],'INSPECTION'),
   ('HN-RS','浩能 辊压分切一体机','HAONENG',['C-RS','A-RS'],'PRODUCTION'),
   ('SY-THK','双元 激光测厚仪','SHUANGYUAN',['C-RS','A-RS'],'INSPECTION'),
   ('HMX-DIE','海目星 激光模切机','HYMSON',['C-DIE','A-DIE'],'PRODUCTION'),
   ('XD-WIND','先导 卷绕机','LEAD',['WIND'],'PRODUCTION'),
   ('ZY-XRAY','正业 X-Ray检测机','ZHENGYE',['XRAY'],'INSPECTION'),
   ('LY-HP','联赢 热压机','UWLASER',['HPRESS'],'PRODUCTION'),
   ('LY-PAIR','联赢 配对机','UWLASER',['PAIR'],'PRODUCTION'),
   ('LY-USW','联赢 超声波焊接机','UWLASER',['USW'],'PRODUCTION'),
   ('LY-SOFT','联赢 软连接焊接机','UWLASER',['SOFT'],'PRODUCTION'),
   ('LY-MYLAR','联赢 包Mylar机','UWLASER',['MYLAR'],'PRODUCTION'),
   ('LY-INS','联赢 入壳机','UWLASER',['INSERT'],'PRODUCTION'),
   ('LY-TOPW','联赢 顶盖激光焊接机','UWLASER',['TOPW'],'PRODUCTION'),
   ('ZYU-HE','卓誉 氦检机','ZHUOYU',['HE1','HE2'],'INSPECTION'),
   ('TD-BAKE','腾达 真空烘烤炉','TENGDA',['BAKE'],'PRODUCTION'),
   ('XD-TRAY','先导 组盘机','LEAD',[],'AUXILIARY'),
   ('JT-LOG','今天国际 化成物流线','JINTIAN',[],'AUXILIARY'),
   ('CY-INJ','超业 注液机','CHAOYE',['INJ1','INJ2'],'PRODUCTION'),
   ('HYN-PIN','恒翼能 密封钉焊接机','HYNN',['PIN'],'PRODUCTION'),
   ('HYN-FORM','恒翼能 预充化成设备','HYNN',['PRECH'],'PRODUCTION'),
   ('HYN-OCV','恒翼能 OCV测试仪','HYNN',['OCV1','OCV2','OCV3'],'INSPECTION'),
   ('HYN-SOAK','恒翼能 静置柜','HYNN',['SOAK','AGING'],'PRODUCTION'),
   ('HYN-DCIR','恒翼能 DCIR测试仪','HYNN',['DCIR'],'INSPECTION'),
   ('HYN-TRAY','恒翼能 拆组盘机','HYNN',[],'AUXILIARY'),
   ('LY-FILM','联赢 包膜机','UWLASER',['FILM'],'PRODUCTION'),
   ('LY-SORT','联赢 分选机','UWLASER',['SORT'],'PRODUCTION')]
hm={m['code']:m['id'] for m in page('/api/masterdata/equipment-models')}
for code,n,s,ops,cat in M:
    if code not in hm:
        hm[code]=C('POST','/api/masterdata/equipment-models',{'code':code,'name':n,'supplierId':sup[s],'operationIds':[OP[o] for o in ops],'category':cat,'activate':True})['id']
# ---- 设备台账（序号 = 设备清单行号）
E=[(1,'正极匀浆','HX-MIX',['C-GLUE-01','C-CERA-01','C-MIX-01']),(2,'负极匀浆','LQ-MIX',['A-GLUE-01','A-MIX-01']),
   (3,'正极涂布','HN-COAT',['C-COAT-01']),(4,'负极涂布','HN-COAT',['A-COAT-01']),(5,'正极涂布-CCD','OPT-CCD',['C-COAT-01']),(6,'负极涂布-CCD','OPT-CCD',['A-COAT-01']),
   (7,'正极涂布-面密度仪','SY-AWG',['C-COAT-01']),(8,'负极涂布-面密度仪','SY-AWG',['A-COAT-01']),(9,'正极辊分','HN-RS',['C-RS-01']),(10,'负极辊分','HN-RS',['A-RS-01']),
   (11,'正极辊分-激光测厚','SY-THK',['C-RS-01']),(12,'负极辊分-激光测厚','SY-THK',['A-RS-01'])]
E+=[(12+k,f'正极模切{k}#','HMX-DIE',[f'C-DIE-{k:02d}']) for k in range(1,11)]
E+=[(22+k,f'卷绕{k}#','XD-WIND',[f'WIND-{k:02d}']) for k in range(1,13)]
E+=[(35,'一次X-ray1#','ZY-XRAY',['XRAY-01']),(36,'一次X-ray2#','ZY-XRAY',['XRAY-02']),(37,'热压机1#','LY-HP',['HPRESS-01']),(38,'热压机2#',None,['HPRESS-02']),
    (39,'NG配对1#','LY-PAIR',['PAIR-01']),(40,'NG配对2#',None,['PAIR-02']),(41,'超声波焊接1#','LY-USW',['USW-01']),(42,'超声波焊接2#',None,['USW-02']),
    (43,'软连接1#','LY-SOFT',['SOFT-01']),(44,'软连接2#',None,['SOFT-02']),(45,'包mylar1#','LY-MYLAR',['MYLAR-01']),(46,'包mylar2#',None,['MYLAR-02']),
    (47,'入壳1#','LY-INS',['INSERT-01']),(48,'入壳2#',None,['INSERT-02']),(49,'顶盖焊接1#','LY-TOPW',['TOPW-01']),(50,'顶盖焊接2#',None,['TOPW-02']),
    (51,'一次氦检1#','ZYU-HE',['HE1-01']),(52,'一次氦检2#','ZYU-HE',['HE1-02']),(53,'一次氦检3#','ZYU-HE',['HE1-03']),(54,'电芯烘烤','TD-BAKE',['BAKE-01']),
    (55,'组盘机1#','XD-TRAY','WS-ASSY'),(56,'组盘机2#','XD-TRAY','WS-ASSY'),(57,'化成物流线','JT-LOG','WS-FORM'),
    (58,'一次注液1#','CY-INJ',['INJ1-01']),(59,'一次注液2#','CY-INJ',['INJ1-02']),(60,'二次注液1#','CY-INJ',['INJ2-01']),(61,'二次注液4#','CY-INJ',['INJ2-02']),
    (62,'密封钉焊接','HYN-PIN',['PIN-01']),(63,'预充1#','HYN-FORM',['PRECH-01']),(64,'预充2#','HYN-FORM',['PRECH-02']),(65,'OCV1#','HYN-OCV',['OCV1-01']),(66,'OCV2#','HYN-OCV',['OCV2-01']),
    (67,'高温浸润','HYN-SOAK',['SOAK-01']),(68,'常温静置','HYN-SOAK',['AGING-01']),(69,'封口焊接','HYN-PIN',['PIN-02']),(70,'OCV3#','HYN-OCV',['OCV3-01']),(71,'OCV4#','HYN-OCV',['OCV3-02']),(72,'OCV5#','HYN-OCV',['OCV3-03']),
    (73,'DCIR','HYN-DCIR',['DCIR-01']),(74,'拆组盘机1#','HYN-TRAY','WS-FORM'),(75,'拆组盘机2#','HYN-TRAY','WS-FORM'),(76,'包膜机','LY-FILM',['FILM-01']),(77,'分选机','LY-SORT',['SORT-01'])]
he={e['code'] for e in page('/api/masterdata/equipment')}
fails=[]
for seq,n,m,where in E:
    code=f'EQ{seq:03d}'
    if code in he: continue
    b={'code':code,'name':n,'assetStatus':'COMMISSIONING','activate':True,'remark':'来自设备对接计划第 %d 行'%seq+('；厂家待定，型号未选'if m is None else '')}
    if m: b['modelId']=hm[m]
    if isinstance(where,list): b['stationIds']=[U[s]['id'] for s in where]
    else: b['workshopId']=U[where]['id']
    try: C('POST','/api/masterdata/equipment',b)
    except RuntimeError as ex:
        b.pop('activate'); 
        try: C('POST','/api/masterdata/equipment',b); fails.append((code,'草稿',str(ex)[:200]))
        except RuntimeError as ex2: fails.append((code,'失败',str(ex2)[:300]))
print('equipment', len(page('/api/masterdata/equipment')), fails)
