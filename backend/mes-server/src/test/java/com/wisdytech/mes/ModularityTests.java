package com.wisdytech.mes;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * 模块边界门禁：任何模块越界调用另一个模块的内部代码，这个测试就失败。
 */
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(MesServerApplication.class);

    @Test
    void verifiesModuleBoundaries() {
        modules.verify();
    }
}
