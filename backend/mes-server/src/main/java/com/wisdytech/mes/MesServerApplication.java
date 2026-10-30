package com.wisdytech.mes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * MES 主程序。承载全部管理业务；产线进出站由独立的 eip 程序负责。
 */
@SpringBootApplication
public class MesServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(MesServerApplication.class, args);
    }
}
