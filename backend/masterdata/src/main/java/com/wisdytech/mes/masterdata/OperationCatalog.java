package com.wisdytech.mes.masterdata;

import com.wisdytech.mes.platform.data.DataStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 工序的公开查询接口（2026-11-25）：EIP 进出站时用它判断赋码工序、校验设备上报的 NG 代码；
 * 工位终端用它显示 NG 代码和要人工录入的结果参数。
 * 结果很小（工厂里的全部工序），调用方可以缓存一小段时间。
 */
public interface OperationCatalog {

    /** 全部工序（不含已删除的） */
    List<OperationRule> all();

    /**
     * 工位终端用（2026-11-25）：工序的名称、NG 代码（带名称）和需要人工录入的产品结果参数（数据来源是人工或没填）。
     * 工序不存在时为空。
     */
    Optional<OperationSheet> sheet(long operationId);

    /** 全部工序的编码和名称（不含已删除的），选择框和显示名称用（2026-11-26 线边库绑定工序） */
    List<OperationRef> refs();

    record OperationRef(long id, String code, Map<String, String> names, DataStatus status) {
    }

    /**
     * @param codingPoint 赋码工序：产品在这里拿到条码
     * @param ngCodes     这道工序登记的 NG 代码；为空表示没登记，不校验
     */
    record OperationRule(long id, String code, DataStatus status, boolean codingPoint, Set<String> ngCodes) {
    }

    record OperationSheet(long id, String code, Map<String, String> names, List<NgCode> ngCodes,
                          List<ResultParam> resultParams) {
    }

    record NgCode(String code, Map<String, String> names) {
    }

    /**
     * @param dataType NUMBER、TEXT、BOOLEAN
     */
    record ResultParam(String code, Map<String, String> names, String dataType, String unit, Integer decimals,
                       boolean required) {
    }
}
