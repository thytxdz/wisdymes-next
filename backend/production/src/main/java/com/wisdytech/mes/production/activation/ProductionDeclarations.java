package com.wisdytech.mes.production.activation;

import com.wisdytech.mes.platform.CodeFormat;
import com.wisdytech.mes.platform.CodeRule;
import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static com.wisdytech.mes.platform.CodeFormat.Segment.date;
import static com.wisdytech.mes.platform.CodeFormat.Segment.serial;
import static com.wisdytech.mes.platform.CodeFormat.Segment.text;

/**
 * 生产管理的权限、编码规则和字典。
 * <ul>
 *   <li>2026-11-25 设备激活：激活和取消激活是同一个特殊动作"激活"；</li>
 *   <li>2026-11-26 物料与线边：线边库（维护）、线边物料单（领料、补料、退料；特殊动作 提交、收料、关闭）、
 *       线边库存（查看、期初导入）；单号规则；补料原因、退料原因两个业务字典。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
public class ProductionDeclarations {

    public static final String ACTIVATION = "production.activation";
    public static final String ACTIVATION_READ = ACTIVATION + ".read";
    public static final String ACTIVATION_ACTIVATE = ACTIVATION + ".activate";

    public static final String LINE_WAREHOUSE = "production.lineWarehouse";
    public static final String LINE_WAREHOUSE_READ = LINE_WAREHOUSE + ".read";
    public static final String LINE_WAREHOUSE_CREATE = LINE_WAREHOUSE + ".create";
    public static final String LINE_WAREHOUSE_EDIT = LINE_WAREHOUSE + ".edit";
    public static final String LINE_WAREHOUSE_DELETE = LINE_WAREHOUSE + ".delete";

    public static final String MATERIAL_REQUEST = "production.materialRequest";
    public static final String MATERIAL_REQUEST_READ = MATERIAL_REQUEST + ".read";
    public static final String MATERIAL_REQUEST_CREATE = MATERIAL_REQUEST + ".create";
    public static final String MATERIAL_REQUEST_EDIT = MATERIAL_REQUEST + ".edit";
    public static final String MATERIAL_REQUEST_DELETE = MATERIAL_REQUEST + ".delete";
    public static final String MATERIAL_REQUEST_SUBMIT = MATERIAL_REQUEST + ".submit";
    public static final String MATERIAL_REQUEST_RECEIVE = MATERIAL_REQUEST + ".receive";
    public static final String MATERIAL_REQUEST_CLOSE = MATERIAL_REQUEST + ".close";

    public static final String LINE_STOCK = "production.lineStock";
    public static final String LINE_STOCK_READ = LINE_STOCK + ".read";
    public static final String LINE_STOCK_IMPORT = LINE_STOCK + ".import";

    public static final String REQUEST_NO = "production.materialRequestNo";
    public static final String SUPPLEMENT_REASON = "production.supplementReason";
    public static final String RETURN_REASON = "production.returnReason";

    @Bean
    PermissionGroup productionActivationPermissions() {
        return new PermissionGroup(ACTIVATION, List.of(PermissionGroup.READ, "activate"));
    }

    @Bean
    PermissionGroup shopFloorLineWarehousePermissions() {
        return new PermissionGroup(LINE_WAREHOUSE,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }

    @Bean
    PermissionGroup shopFloorMaterialRequestPermissions() {
        return new PermissionGroup(MATERIAL_REQUEST, List.of(PermissionGroup.READ, PermissionGroup.CREATE,
                PermissionGroup.EDIT, PermissionGroup.DELETE, "submit", "receive", "close"));
    }

    @Bean
    PermissionGroup shopFloorLineStockPermissions() {
        return new PermissionGroup(LINE_STOCK, List.of(PermissionGroup.READ, PermissionGroup.IMPORT));
    }

    @Bean
    PermissionGroup shopFloorCodeRulePermissions() {
        return new PermissionGroup("production.codeRule", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup shopFloorDictPermissions() {
        return new PermissionGroup("production.dict", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    /** 线边物料单号（领料、补料、退料共用），例如 MR2611260001 */
    @Bean
    CodeRule shopFloorMaterialRequestNo() {
        return new CodeRule(REQUEST_NO, CodeFormat.of(text("MR"), date("yyMMdd"),
                serial(4, 1, CodeFormat.Reset.DAILY)));
    }

    @Bean
    Dictionary shopFloorSupplementReason() {
        return Dictionary.business(SUPPLEMENT_REASON, List.of("SCRAP", "QUALITY", "OVER_CONSUMPTION", "PLAN_CHANGE"));
    }

    @Bean
    Dictionary shopFloorReturnReason() {
        return Dictionary.business(RETURN_REASON, List.of("SURPLUS", "QUALITY", "WRONG_MATERIAL", "PLAN_CHANGE"));
    }
}
