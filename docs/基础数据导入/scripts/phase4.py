import api
api.login('admin','dev-admin-2026'); C=api.call
def zh(z,e=None): return {'zh-CN':z,'en-US':e or z}
def page(path, **p):
    r=C('GET',path,params={'size':500,**p}); return r['items'] if isinstance(r,dict) else r
G={g['code']:g['id'] for g in page('/api/masterdata/material-groups')}
if 'STRUCT' not in G:
    G['STRUCT']=C('POST','/api/masterdata/material-groups',{'code':'STRUCT','name':'结构件','parentId':G['RAW'],'activate':True,'remark':'盖板、壳体、连接片、绝缘件等'})['id']
# 编码, 名称, 规格, 版本, 单位, 物料组, 备注
MAT=[('BACA000103','磷酸亚铁锂','DF-5','A','g','RAW'),('MCD0016','导电剂','Li-2160（导电炭黑 SP）','A','g','RAW'),('BACD000040','导电剂','LB156-42（碳纳米管浆料）','B','g','RAW'),
 ('MBD0074','聚偏氟乙烯粘结剂','FL2032','A','g','RAW'),('BASL000001','N-甲基吡咯烷酮','NMP','A','g','RAW'),('ALAK004071','勃姆石陶瓷粉','BG613','A','g','RAW'),
 ('BABD000016','聚偏氟乙烯粘结剂','6020','A','g','RAW'),('MAN0011','人造石墨','AML906-2','A','g','RAW'),('MBD0083','丁苯橡胶粘结剂','GD1331L','A','g','RAW'),
 ('BABD000052','羧甲基纤维素钠粘结剂','2800','A','g','RAW'),('BASL000000','去离子水','H2O','A','g','RAW'),('MCU0744','锂电池铜箔（量产）','633mm*6μm(普抗)','A','g','RAW'),
 ('MAL0392','锂电池铝箔（量产）','621mm*（12+1+1）μm，三列，单列涂炭宽158mm，中间留白49mm，两侧留白24.5mm','A','g','RAW'),('MSP0415','隔离膜','14+3+3','A','m2','RAW'),
 ('MEL0067','电解液','LF1R039','A','g','RAW'),('MMY0194','二维码胶带','30um*25mm*300m','A','cm2','AUX'),('MMY0192','茶色高温胶带','40mm*30um','A','cm2','AUX'),
 ('MMY0124','茶色高温胶带','0.060*20mm','A','cm2','AUX'),('MMY0288','绿色绝缘胶带','20mm*30μm','A','cm2','AUX'),('MMY0005','绿色绝缘胶带','30*0.03mm（PP）','A','cm2','AUX'),
 ('BAMY000030','锂电池胶带','10mm×30μm','A','cm2','AUX'),('MMY0049','茶色高温绝缘胶带','0.035mm*48mm','A','cm2','AUX'),('MMY0188','蓝色绝缘胶带','0.110mm*197mm','A','cm2','AUX'),
 ('2101702XCV13A','电芯盖板','总成','A','EA','STRUCT'),('2101703XCV13A','电芯壳体','AL3003-H14','A','EA','STRUCT'),('2101709XCV13A','裸电芯绝缘片','PP','A','EA','STRUCT'),
 ('2101710XCV13A','正极连接片','Al 1060','A','EA','STRUCT'),('2101714XCE05A','负极连接片','Cu T2','A','EA','STRUCT'),('2101703XCP01A','注液孔盖','AL 3003 H14','B','EA','STRUCT'),
 ('2101720XCE05A','顶盖贴片','PC','A','EA','STRUCT'),('2101721XCE05A','底托板','PP','A','EA','STRUCT'),('2101704XCP01A','注液孔塞','30% PP HJ400+70%Vistamaxx6202','B','EA','STRUCT'),
 # 产品与 MES 自用半成品
 ('2101700XCV13A','CV13 方形铝壳电芯','CV13 方形铝壳 LFP 电芯（电解液 250 g）','B','EA','FG'),
 ('CV13-C-GLUE','CV13 正极 PVDF 胶液','固含量 7%','A','kg','SFG'),('CV13-A-GLUE','CV13 负极 CMC 胶液','固含量 1.2%','A','kg','SFG'),
 ('CV13-C-SLURRY','CV13 正极浆料','固含量 60%','A','kg','SFG'),('CV13-CERA-SLURRY','CV13 陶瓷浆料','固含量 34%','A','kg','SFG'),
 ('CV13-C-ROLL','CV13 正极极片卷','模切后','A','m','SFG'),('CV13-A-ROLL','CV13 负极极片卷','模切后','A','m','SFG')]
have={m['code'] for m in page('/api/masterdata/materials')}
for code,n,spec,ver,unit,grp in MAT:
    if code in have: continue
    mes=code.startswith('CV13-')
    b={'code':code,'name':n,'spec':spec,'unit':unit,'bomUnit':unit,'stockUnit':'kg' if unit=='g' else unit,'groupId':G[grp],'activate':True,
       'remark':('MES 自用物料（ERP 没有），' if mes else '')+('来自 CV13 量产 BOM，物料版本 '+ver if not mes else '工艺流程 / 配方使用')}
    C('POST','/api/masterdata/materials',b)
print('materials',len(page('/api/masterdata/materials')))
