package com.wisdytech.mes.masterdata.bom;

/**
 * BOM 的来源。ERP 同步来的 BOM 在 MES 里也能改；ERP 同版本再同步时按 ERP 最新数据覆盖。
 */
public enum BomSource {
    MES,
    ERP
}
