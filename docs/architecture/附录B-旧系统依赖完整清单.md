# 附录 B：旧系统依赖完整清单

> 生成日期：2026-10-27。数据来源：本机已构建的 7 个服务可运行包（bd、wm、qm、info、pp、eq、facenter）内的 `BOOT-INF/lib`，以及前端各仓库的 `package.json`。eip、msghandler、edi、spc、datacenter、trace 这 6 个服务没有可运行包，未包含在内，实际依赖只会更多。

- 不同的第三方库：**608 种**；按"库 + 版本"统计：**658 个**。
- 同一个库同时存在多个版本的：**47 种**，例如 `antlr4-runtime`（2 个版本）、`archaius-core`（2 个版本）、`asm`（2 个版本）、`bcpkix-jdk15on`（2 个版本）、`bcprov-jdk15on`（2 个版本）、`commons-beanutils`（2 个版本）、`commons-collections`（2 个版本）、`commons-collections4`（2 个版本） 等。
- 每个服务单独打包 440～555 个库，单个可运行包 213～254 MB。

每一类后面写的是新系统的处理方式。"出现在"一栏列出包含该库的服务：bd 是基础数据，wm 是仓储，qm 是质量，info 是信息中心，pp 是生产，eq 是设备，facenter 是平台底座。

## 一、后端（Java）

### 公司闭源构件（5 种）

**新系统处理：** 新系统重写为可见代码，或直接取消

| 库 | 版本 | 出现在 |
|---|---|---|
| `common-utils` | 1.4 | 全部 7 个 |
| `lic` | 4.0.0 | facenter |
| `prometheus-utils` | 1.0-SNAPSHOT | 全部 7 个 |
| `wisdytech-octrans` | 4.0-SNAPSHOT | 全部 7 个 |
| `xxljob-autoregister-spring-boot-starter` | 1.0.0-SNAPSHOT | wm、qm、info、pp、eq、facenter |

### 旧系统自身模块（20 种）

**新系统处理：** 被新的模块化单体取代

| 库 | 版本 | 出现在 |
|---|---|---|
| `bd-api` | 4.3 | bd、wm、qm、pp、eq |
| `bd-service` | 4.3 | bd |
| `edi-api` | 4.3 | bd、wm、qm、pp、eq |
| `eq-api` | 4.3 | bd、wm、qm、pp、eq |
| `eq-service` | 4.3 | eq |
| `facenter-info-api` | 1.3 | info、facenter |
| `facenter-info-service` | 1.3 | info |
| `facenter-lcdp-action` | 1.3 | facenter |
| `facenter-lcdp-api` | 1.3 | qm、facenter |
| `facenter-lcdp-service` | 1.3 | facenter |
| `facenter-wpf-action` | 1.3 | facenter |
| `facenter-wpf-action-common` | 1.3 | 全部 7 个 |
| `facenter-wpf-api` | 1.3 | 全部 7 个 |
| `facenter-wpf-service` | 1.3 | facenter |
| `pp-api` | 4.3 | bd、pp |
| `pp-service` | 4.3 | pp |
| `qm-api` | 4.3 | bd、qm |
| `qm-service` | 4.3 | qm |
| `wm-api` | 4.3 | bd、wm |
| `wm-service` | 4.3 | wm |

### 被误打包进生产的测试与构建工具（97 种）

**新系统处理：** 必须移除；新系统用构建门禁禁止

| 库 | 版本 | 出现在 |
|---|---|---|
| `aether-api` | 1.7 | 全部 7 个 |
| `aether-impl` | 1.7 | 全部 7 个 |
| `aether-spi` | 1.7 | 全部 7 个 |
| `aether-util` | 1.7 | 全部 7 个 |
| `apiguardian-api` | 1.1.0 | 全部 7 个 |
| `assertj-core` | 3.16.1 | 全部 7 个 |
| `backport-util-concurrent` | 3.1 | 全部 7 个 |
| `checkstyle` | 8.19 | 全部 7 个 |
| `classworlds` | 1.1-alpha-2 | 全部 7 个 |
| `commons-chain` | 1.1 | 全部 7 个 |
| `commons-digester` | 1.6 | 全部 7 个 |
| `commons-validator` | 1.3.1 | 全部 7 个 |
| `doxia-core` | 1.2 | 全部 7 个 |
| `doxia-decoration-model` | 1.4 | 全部 7 个 |
| `doxia-integration-tools` | 1.6 | 全部 7 个 |
| `doxia-logging-api` | 1.4 | 全部 7 个 |
| `doxia-module-fml` | 1.4 | 全部 7 个 |
| `doxia-module-xhtml` | 1.4 | 全部 7 个 |
| `doxia-sink-api` | 1.4 | 全部 7 个 |
| `doxia-site-renderer` | 1.4 | 全部 7 个 |
| `ecj` | 3.18.0 | wm、qm、info、pp、eq、facenter |
| `hamcrest` | 2.2 | 全部 7 个 |
| `jcommander` | 1.48 | 全部 7 个 |
| `jsonassert` | 1.5.0 | 全部 7 个 |
| `junit` | 4.13.2 | 全部 7 个 |
| `junit-jupiter` | 5.6.3 | 全部 7 个 |
| `junit-jupiter-api` | 5.6.3 | 全部 7 个 |
| `junit-jupiter-engine` | 5.6.3 | 全部 7 个 |
| `junit-jupiter-params` | 5.6.3 | 全部 7 个 |
| `junit-platform-commons` | 1.6.3 | 全部 7 个 |
| `junit-platform-engine` | 1.6.3 | 全部 7 个 |
| `junit-vintage-engine` | 5.6.3 | 全部 7 个 |
| `maven-aether-provider` | 3.0 | 全部 7 个 |
| `maven-archiver` | 3.5.0 | 全部 7 个 |
| `maven-artifact` | 3.0 | 全部 7 个 |
| `maven-artifact-manager` | 2.2.1 | 全部 7 个 |
| `maven-artifact-transfer` | 0.10.1 | 全部 7 个 |
| `maven-checkstyle-plugin` | 3.1.0 | 全部 7 个 |
| `maven-common-artifact-filters` | 3.0.0 | 全部 7 个 |
| `maven-core` | 3.0 | 全部 7 个 |
| `maven-invoker` | 3.0.0 | 全部 7 个 |
| `maven-javadoc-plugin` | 3.2.0 | 全部 7 个 |
| `maven-model` | 3.0 | 全部 7 个 |
| `maven-model-builder` | 3.0 | 全部 7 个 |
| `maven-plugin-annotations` | 3.5 | 全部 7 个 |
| `maven-plugin-api` | 3.0 | 全部 7 个 |
| `maven-plugin-descriptor` | 2.2.1 | 全部 7 个 |
| `maven-plugin-registry` | 2.2.1 | 全部 7 个 |
| `maven-profile` | 2.2.1 | 全部 7 个 |
| `maven-project` | 2.2.1 | 全部 7 个 |
| `maven-reporting-api` | 3.0 | 全部 7 个 |
| `maven-reporting-impl` | 2.3 | 全部 7 个 |
| `maven-repository-metadata` | 3.0 | 全部 7 个 |
| `maven-settings` | 3.0 | 全部 7 个 |
| `maven-settings-builder` | 3.0 | 全部 7 个 |
| `maven-shared-utils` | 0.6 | 全部 7 个 |
| `maven-source-plugin` | 3.2.1 | 全部 7 个 |
| `maven-surefire-common` | 2.22.0 | 全部 7 个 |
| `maven-surefire-plugin` | 2.22.0 | 全部 7 个 |
| `maven-toolchain` | 2.2.1 | 全部 7 个 |
| `mockito-core` | 3.3.3 | 全部 7 个 |
| `mockito-junit-jupiter` | 3.3.3 | 全部 7 个 |
| `opentest4j` | 1.2.0 | 全部 7 个 |
| `org.jacoco.agent` | 0.8.5-runtime | info、eq、facenter |
| `oro` | 2.0.8 | 全部 7 个 |
| `picocli` | 3.9.5 | 全部 7 个 |
| `plexus-archiver` | 4.2.1 | 全部 7 个 |
| `plexus-cipher` | 1.4 | 全部 7 个 |
| `plexus-classworlds` | 2.2.3 | 全部 7 个 |
| `plexus-component-annotations` | 1.7.1 | 全部 7 个 |
| `plexus-container-default` | 1.0-alpha-9 | 全部 7 个 |
| `plexus-i18n` | 1.0-beta-7 | 全部 7 个 |
| `plexus-interactivity-api` | 1.0-alpha-6 | 全部 7 个 |
| `plexus-interpolation` | 1.24 | 全部 7 个 |
| `plexus-io` | 3.2.0 | 全部 7 个 |
| `plexus-java` | 1.0.5 | 全部 7 个 |
| `plexus-resources` | 1.1.0 | 全部 7 个 |
| `plexus-sec-dispatcher` | 1.3 | 全部 7 个 |
| `plexus-utils` | 3.0.24 | 全部 7 个 |
| `plexus-velocity` | 1.1.8 | 全部 7 个 |
| `qdox` | 2.0-M10 | 全部 7 个 |
| `sisu-guice` | 2.1.7-noaop | 全部 7 个 |
| `sisu-inject-bean` | 1.4.2 | 全部 7 个 |
| `sisu-inject-plexus` | 1.4.2 | 全部 7 个 |
| `spring-boot-starter-test` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-test` | 2.3.12.RELEASE | bd、qm、info、pp、eq、facenter |
| `spring-boot-test-autoconfigure` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-test` | 5.2.15.RELEASE | 全部 7 个 |
| `sslext` | 1.2-0 | 全部 7 个 |
| `struts-core` | 1.3.8 | 全部 7 个 |
| `struts-taglib` | 1.3.8 | 全部 7 个 |
| `struts-tiles` | 1.3.8 | 全部 7 个 |
| `surefire-api` | 2.22.0 | 全部 7 个 |
| `surefire-booter` | 2.22.0 | 全部 7 个 |
| `surefire-logger-api` | 2.22.0 | 全部 7 个 |
| `wagon-provider-api` | 2.4 | 全部 7 个 |
| `xmlunit-core` | 2.7.0 | 全部 7 个 |

### 分布式服务治理（76 种）

**新系统处理：** 全部取消：模块化单体内部直接调用，使用本地事务

| 库 | 版本 | 出现在 |
|---|---|---|
| `apm-toolkit-logback` | 1.x-8.6.0 | 全部 7 个 |
| `apm-toolkit-trace` | 8.9.0 | 全部 7 个 |
| `archaius-core` | 0.7.6、0.7.7 | 全部 7 个 |
| `dubbo` | 3.0.10 | 全部 7 个 |
| `dubbo-cluster` | 3.0.10 | 全部 7 个 |
| `dubbo-common` | 3.0.10 | 全部 7 个 |
| `dubbo-configcenter-nacos` | 3.0.10 | 全部 7 个 |
| `dubbo-container-api` | 3.0.10 | 全部 7 个 |
| `dubbo-metadata-api` | 3.0.10 | 全部 7 个 |
| `dubbo-registry-api` | 3.0.10 | 全部 7 个 |
| `dubbo-registry-nacos` | 3.0.10 | 全部 7 个 |
| `dubbo-remoting-api` | 3.0.10 | 全部 7 个 |
| `dubbo-rpc-api` | 3.0.10 | 全部 7 个 |
| `dubbo-serialization-api` | 3.0.10 | 全部 7 个 |
| `dubbo-spring-boot-autoconfigure` | 3.0.10 | 全部 7 个 |
| `dubbo-spring-boot-autoconfigure-compatible` | 3.0.10 | 全部 7 个 |
| `dubbo-spring-boot-starter` | 3.0.10 | 全部 7 个 |
| `feign-core` | 10.12、11.6 | 全部 7 个 |
| `feign-form` | 3.8.0 | 全部 7 个 |
| `feign-form-spring` | 3.8.0 | 全部 7 个 |
| `feign-hystrix` | 10.12 | bd、wm、qm、pp、eq |
| `feign-jaxrs` | 10.12、11.6 | 全部 7 个 |
| `feign-jaxrs2` | 10.12、11.6 | 全部 7 个 |
| `feign-slf4j` | 10.12 | 全部 7 个 |
| `hystrix-core` | 1.5.18 | 全部 7 个 |
| `nacos-auth-plugin` | 2.1.0 | 全部 7 个 |
| `nacos-client` | 2.1.0 | 全部 7 个 |
| `nacos-consul-adapter` | 0.0.5.M | facenter |
| `nacos-encryption-plugin` | 2.1.0 | 全部 7 个 |
| `netflix-commons-util` | 0.1.1、0.3.0 | 全部 7 个 |
| `netflix-statistics` | 0.1.1 | 全部 7 个 |
| `opentracing-api` | 0.33.0 | info、eq、facenter |
| `opentracing-noop` | 0.33.0 | info、eq、facenter |
| `opentracing-util` | 0.33.0 | info、eq、facenter |
| `ribbon` | 2.3.0 | 全部 7 个 |
| `ribbon-core` | 2.3.0 | 全部 7 个 |
| `ribbon-httpclient` | 2.3.0 | 全部 7 个 |
| `ribbon-loadbalancer` | 2.3.0 | 全部 7 个 |
| `ribbon-transport` | 2.3.0 | 全部 7 个 |
| `rxjava` | 1.3.8、3.1.8 | 全部 7 个 |
| `rxnetty` | 0.4.9 | 全部 7 个 |
| `rxnetty-contexts` | 0.4.9 | 全部 7 个 |
| `rxnetty-servo` | 0.4.9 | 全部 7 个 |
| `seata-all` | 1.4.3-SNAPSHOT | bd、wm、qm、pp、eq、facenter |
| `seata-spring-boot-starter` | 1.4.3-SNAPSHOT | bd、wm、qm、pp、eq、facenter |
| `sentinel-annotation-aspectj` | 1.8.1 | 全部 7 个 |
| `sentinel-cluster-client-default` | 1.8.1 | 全部 7 个 |
| `sentinel-cluster-common-default` | 1.8.1 | 全部 7 个 |
| `sentinel-cluster-server-default` | 1.8.1 | 全部 7 个 |
| `sentinel-core` | 1.8.1 | 全部 7 个 |
| `sentinel-datasource-extension` | 1.8.1、1.8.4 | 全部 7 个 |
| `sentinel-datasource-nacos` | 1.8.1、1.8.4 | 全部 7 个 |
| `sentinel-parameter-flow-control` | 1.8.1 | 全部 7 个 |
| `sentinel-reactor-adapter` | 1.8.1 | 全部 7 个 |
| `sentinel-spring-webflux-adapter` | 1.8.1 | 全部 7 个 |
| `sentinel-spring-webmvc-adapter` | 1.8.1 | 全部 7 个 |
| `sentinel-transport-common` | 1.8.1 | 全部 7 个 |
| `sentinel-transport-simple-http` | 1.8.1 | 全部 7 个 |
| `servo-core` | 0.10.1、0.12.21 | 全部 7 个 |
| `servo-internal` | 0.10.1 | bd、wm、qm、pp、eq |
| `spring-cloud-alibaba-commons` | 2.2.7.RELEASE | 全部 7 个 |
| `spring-cloud-alibaba-sentinel-datasource` | 2.2.7.RELEASE | 全部 7 个 |
| `spring-cloud-circuitbreaker-sentinel` | 2.2.7.RELEASE | 全部 7 个 |
| `spring-cloud-commons` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-context` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-netflix-archaius` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-netflix-ribbon` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-openfeign-core` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-starter` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-starter-alibaba-nacos-config` | 2.2.7.RELEASE | 全部 7 个 |
| `spring-cloud-starter-alibaba-nacos-discovery` | 2.2.7.RELEASE | 全部 7 个 |
| `spring-cloud-starter-alibaba-sentinel` | 2.2.7.RELEASE | 全部 7 个 |
| `spring-cloud-starter-netflix-archaius` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-starter-netflix-ribbon` | 2.2.9.RELEASE | 全部 7 个 |
| `spring-cloud-starter-openfeign` | 2.2.10.RELEASE、3.1.2 | 全部 7 个 |
| `spring-security-rsa` | 1.0.9.RELEASE | 全部 7 个 |

### 消息队列与定时任务（5 种）

**新系统处理：** 取消：改用 Spring Modulith 事件登记表和数据库锁定时任务；MQTT 只用于设备采集

| 库 | 版本 | 出现在 |
|---|---|---|
| `amqp-client` | 5.9.0 | qm、pp、eq、facenter |
| `spring-amqp` | 2.2.18.RELEASE | qm、pp、eq、facenter |
| `spring-boot-starter-amqp` | 2.3.12.RELEASE | qm、pp、eq、facenter |
| `spring-rabbit` | 2.2.18.RELEASE | qm、pp、eq、facenter |
| `xxl-job-core` | 2.3.0 | wm、qm、info、pp、eq、facenter |

### 缓存与分布式锁（11 种）

**新系统处理：** 取消 Redis 系列：改用进程内缓存（Caffeine）和数据库锁

| 库 | 版本 | 出现在 |
|---|---|---|
| `cache-api` | 1.1.1 | 全部 7 个 |
| `caffeine` | 2.8.8 | bd、wm、qm、pp、eq、facenter |
| `concurrentlinkedhashmap-lru` | 1.4.2 | 全部 7 个 |
| `ehcache` | 3.8.1 | 全部 7 个 |
| `jedis` | 3.3.0 | 全部 7 个 |
| `lettuce-core` | 5.3.7.RELEASE | 全部 7 个 |
| `redisson` | 3.39.0 | 全部 7 个 |
| `shiro-redis` | 3.3.1 | 全部 7 个 |
| `spring-boot-starter-data-redis` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-data-keyvalue` | 2.3.9.RELEASE | 全部 7 个 |
| `spring-data-redis` | 2.3.9.RELEASE | 全部 7 个 |

### 数据访问（62 种）

**新系统处理：** 保留 MyBatis-Plus（升级到新版本）、HikariCP 和 PostgreSQL 驱动；分库分表、多数据库驱动、Druid 全部取消；迁移改用 Flyway

| 库 | 版本 | 出现在 |
|---|---|---|
| `commons-pool` | 1.6 | bd、wm、qm、pp、eq、facenter |
| `commons-pool2` | 2.8.1 | 全部 7 个 |
| `druid` | 1.2.11、1.2.6 | 全部 7 个 |
| `druid-spring-boot-starter` | 1.2.6 | bd、wm、qm、eq、facenter |
| `dynamic-datasource-spring-boot-starter` | 3.5.1 | info、facenter |
| `encrypt-core-api` | 4.1.1 | 全部 7 个 |
| `encrypt-core-common` | 4.1.1 | pp |
| `encrypt-core-merge` | 4.1.1 | pp |
| `encrypt-core-rewrite` | 4.1.1 | pp |
| `HikariCP` | 3.4.5 | 全部 7 个 |
| `jsqlparser` | 3.2、4.0 | 全部 7 个 |
| `liquibase-core` | 3.8.9 | facenter |
| `master-slave-core-route` | 4.1.1 | pp |
| `mssql-jdbc` | 9.4.1.jre8 | 全部 7 个 |
| `mybatis` | 3.5.5、3.5.6 | 全部 7 个 |
| `mybatis-plus` | 3.4.2 | 全部 7 个 |
| `mybatis-plus-annotation` | 3.4.2 | 全部 7 个 |
| `mybatis-plus-boot-starter` | 3.4.2 | 全部 7 个 |
| `mybatis-plus-core` | 3.4.1、3.4.2 | 全部 7 个 |
| `mybatis-plus-extension` | 3.4.1、3.4.2 | 全部 7 个 |
| `mybatis-plus-generator` | 3.4.1 | wm、qm、info、pp、eq、facenter |
| `mybatis-spring` | 2.0.5 | 全部 7 个 |
| `mybatis-spring-boot-autoconfigure` | 2.1.3 | bd、wm、qm、info、eq、facenter |
| `mybatis-spring-boot-starter` | 2.1.3 | bd、wm、qm、info、eq、facenter |
| `mysql-connector-java` | 8.0.23 | 全部 7 个 |
| `ojdbc7` | 12.1.0.2 | 全部 7 个 |
| `p6spy` | 3.9.1 | 全部 7 个 |
| `pagehelper` | 5.2.0 | bd、wm、qm、info、eq、facenter |
| `pagehelper-spring-boot-autoconfigure` | 1.3.0 | bd、wm、qm、info、eq、facenter |
| `pagehelper-spring-boot-starter` | 1.3.0 | bd、wm、qm、info、eq、facenter |
| `shadow-core-rewrite` | 4.1.1 | pp |
| `sharding-core-api` | 4.1.1 | 全部 7 个 |
| `sharding-core-common` | 4.1.1 | pp |
| `sharding-core-execute` | 4.1.1 | pp |
| `sharding-core-merge` | 4.1.1 | pp |
| `sharding-core-rewrite` | 4.1.1 | pp |
| `sharding-core-route` | 4.1.1 | pp |
| `sharding-jdbc-core` | 4.1.1 | pp |
| `sharding-jdbc-spring-boot-starter` | 4.1.1 | pp |
| `sharding-spring-boot-util` | 4.1.1 | pp |
| `sharding-transaction-core` | 4.1.1 | pp |
| `sharding-transaction-spring` | 4.1.1 | pp |
| `shardingsphere-common` | 4.1.1 | 全部 7 个 |
| `shardingsphere-executor` | 4.1.1 | pp |
| `shardingsphere-merge` | 4.1.1 | pp |
| `shardingsphere-pluggable` | 4.1.1 | pp |
| `shardingsphere-rewrite-engine` | 4.1.1 | pp |
| `shardingsphere-route` | 4.1.1 | pp |
| `shardingsphere-spi` | 4.1.1 | 全部 7 个 |
| `shardingsphere-sql-parser-binder` | 4.1.1 | 全部 7 个 |
| `shardingsphere-sql-parser-engine` | 4.1.1 | 全部 7 个 |
| `shardingsphere-sql-parser-mysql` | 4.1.1 | pp |
| `shardingsphere-sql-parser-oracle` | 4.1.1 | pp |
| `shardingsphere-sql-parser-postgresql` | 4.1.1 | pp |
| `shardingsphere-sql-parser-spi` | 4.1.1 | 全部 7 个 |
| `shardingsphere-sql-parser-sql92` | 4.1.1 | pp |
| `shardingsphere-sql-parser-sqlserver` | 4.1.1 | pp |
| `shardingsphere-sql-parser-statement` | 4.1.1 | 全部 7 个 |
| `spring-boot-starter-jdbc` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-jdbc` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-orm` | 5.2.15.RELEASE | facenter |
| `spring-tx` | 5.2.15.RELEASE | 全部 7 个 |

### 时序、搜索与大数据（39 种）

**新系统处理：** 取消：PostgreSQL 分区表加冷数据列式文件（DuckDB 查询）取代

| 库 | 版本 | 出现在 |
|---|---|---|
| `aggs-matrix-stats-client` | 7.6.2 | 全部 7 个 |
| `commons-net` | 3.6 | 全部 7 个 |
| `elasticsearch` | 7.6.2 | 全部 7 个 |
| `elasticsearch-cli` | 7.6.2 | 全部 7 个 |
| `elasticsearch-core` | 7.6.2 | 全部 7 个 |
| `elasticsearch-geo` | 7.6.2 | 全部 7 个 |
| `elasticsearch-rest-client` | 7.6.2 | 全部 7 个 |
| `elasticsearch-rest-high-level-client` | 7.6.2 | 全部 7 个 |
| `elasticsearch-secure-sm` | 7.6.2 | 全部 7 个 |
| `elasticsearch-x-content` | 7.6.2 | 全部 7 个 |
| `HdrHistogram` | 2.1.12、2.1.9 | 全部 7 个 |
| `hppc` | 0.8.1 | 全部 7 个 |
| `influxdb-java` | 2.15、2.18 | info、eq、facenter |
| `kryo` | 5.6.2 | 全部 7 个 |
| `lang-mustache-client` | 7.6.2 | 全部 7 个 |
| `LatencyUtils` | 2.0.3 | 全部 7 个 |
| `lucene-analyzers-common` | 8.4.0 | 全部 7 个 |
| `lucene-backward-codecs` | 8.4.0 | 全部 7 个 |
| `lucene-core` | 8.4.0 | 全部 7 个 |
| `lucene-grouping` | 8.4.0 | 全部 7 个 |
| `lucene-highlighter` | 8.4.0 | 全部 7 个 |
| `lucene-join` | 8.4.0 | 全部 7 个 |
| `lucene-memory` | 8.4.0 | 全部 7 个 |
| `lucene-misc` | 8.4.0 | 全部 7 个 |
| `lucene-queries` | 8.4.0 | 全部 7 个 |
| `lucene-queryparser` | 8.4.0 | 全部 7 个 |
| `lucene-sandbox` | 8.4.0 | 全部 7 个 |
| `lucene-spatial` | 8.4.0 | 全部 7 个 |
| `lucene-spatial-extras` | 8.4.0 | 全部 7 个 |
| `lucene-spatial3d` | 8.4.0 | 全部 7 个 |
| `lucene-suggest` | 8.4.0 | 全部 7 个 |
| `mapper-extras-client` | 7.6.2 | 全部 7 个 |
| `minlog` | 1.3.1 | 全部 7 个 |
| `msgpack-core` | 0.8.16、0.8.20 | info、eq、facenter |
| `parent-join-client` | 7.6.2 | 全部 7 个 |
| `rank-eval-client` | 7.6.2 | 全部 7 个 |
| `reflectasm` | 1.11.9 | 全部 7 个 |
| `snappy` | 0.4 | 全部 7 个 |
| `t-digest` | 3.2 | 全部 7 个 |

### 安全认证（18 种）

**新系统处理：** Shiro 换成 Spring Security

| 库 | 版本 | 出现在 |
|---|---|---|
| `bcpkix-jdk15on` | 1.64、1.68 | 全部 7 个 |
| `bcprov-jdk15on` | 1.64、1.68 | 全部 7 个 |
| `encoder` | 1.2.2 | 全部 7 个 |
| `shiro-cache` | 1.7.1 | 全部 7 个 |
| `shiro-config-core` | 1.7.1 | 全部 7 个 |
| `shiro-config-ogdl` | 1.7.1 | 全部 7 个 |
| `shiro-core` | 1.7.1 | 全部 7 个 |
| `shiro-crypto-cipher` | 1.7.1 | 全部 7 个 |
| `shiro-crypto-core` | 1.7.1 | 全部 7 个 |
| `shiro-crypto-hash` | 1.7.1 | 全部 7 个 |
| `shiro-event` | 1.7.1 | 全部 7 个 |
| `shiro-lang` | 1.7.1 | 全部 7 个 |
| `shiro-spring` | 1.7.1 | 全部 7 个 |
| `shiro-web` | 1.7.1 | 全部 7 个 |
| `spring-security-config` | 5.3.9.RELEASE | facenter |
| `spring-security-core` | 5.3.9.RELEASE | facenter |
| `spring-security-crypto` | 5.3.9.RELEASE | 全部 7 个 |
| `spring-security-web` | 5.3.9.RELEASE | facenter |

### 工作流、脚本与模板引擎（69 种）

**新系统处理：** 取消：审批流改为自研轻量状态机，不提供脚本引擎，模板引擎只保留一种

| 库 | 版本 | 出现在 |
|---|---|---|
| `antlr` | 2.7.7 | 全部 7 个 |
| `antlr-runtime` | 3.5.2 | bd、wm、qm、pp、eq、facenter |
| `antlr4` | 4.8 | bd、wm、qm、pp、eq、facenter |
| `antlr4-runtime` | 4.7.2、4.8 | 全部 7 个 |
| `attoparser` | 2.0.5.RELEASE | 全部 7 个 |
| `aviator` | 5.3.1 | 全部 7 个 |
| `compiler` | 0.9.6 | 全部 7 个 |
| `flowable-bpmn-converter` | 6.4.2 | facenter |
| `flowable-bpmn-layout` | 6.4.2 | facenter |
| `flowable-bpmn-model` | 6.4.2 | facenter |
| `flowable-cmmn-api` | 6.4.2 | facenter |
| `flowable-cmmn-converter` | 6.4.2 | facenter |
| `flowable-cmmn-image-generator` | 6.4.2 | facenter |
| `flowable-cmmn-json-converter` | 6.4.2 | facenter |
| `flowable-cmmn-model` | 6.4.2 | facenter |
| `flowable-content-api` | 6.4.2 | facenter |
| `flowable-dmn-api` | 6.4.2 | facenter |
| `flowable-dmn-json-converter` | 6.4.2 | facenter |
| `flowable-dmn-model` | 6.4.2 | facenter |
| `flowable-dmn-xml-converter` | 6.4.2 | facenter |
| `flowable-engine` | 6.4.2 | facenter |
| `flowable-engine-common` | 6.4.2 | facenter |
| `flowable-engine-common-api` | 6.4.2 | facenter |
| `flowable-entitylink-service` | 6.4.2 | facenter |
| `flowable-entitylink-service-api` | 6.4.2 | facenter |
| `flowable-eventsubscription-service` | 6.4.2 | facenter |
| `flowable-eventsubscription-service-api` | 6.4.2 | facenter |
| `flowable-form-api` | 6.4.2 | facenter |
| `flowable-form-json-converter` | 6.4.2 | facenter |
| `flowable-form-model` | 6.4.2 | facenter |
| `flowable-identitylink-service` | 6.4.2 | facenter |
| `flowable-identitylink-service-api` | 6.4.2 | facenter |
| `flowable-idm-api` | 6.4.2 | facenter |
| `flowable-idm-engine` | 6.4.2 | facenter |
| `flowable-idm-engine-configurator` | 6.4.2 | facenter |
| `flowable-image-generator` | 6.4.2 | facenter |
| `flowable-job-service` | 6.4.2 | facenter |
| `flowable-job-service-api` | 6.4.2 | facenter |
| `flowable-job-spring-service` | 6.4.2 | facenter |
| `flowable-json-converter` | 6.4.2 | facenter |
| `flowable-process-validation` | 6.4.2 | facenter |
| `flowable-spring` | 6.4.2 | facenter |
| `flowable-spring-boot-autoconfigure` | 6.4.2 | facenter |
| `flowable-spring-common` | 6.4.2 | facenter |
| `flowable-spring-security` | 6.4.2 | facenter |
| `flowable-task-service` | 6.4.2 | facenter |
| `flowable-task-service-api` | 6.4.2 | facenter |
| `flowable-ui-common` | 6.4.2 | facenter |
| `flowable-ui-modeler-conf` | 6.4.2 | facenter |
| `flowable-ui-modeler-logic` | 6.4.2 | facenter |
| `flowable-ui-modeler-rest` | 6.4.2 | facenter |
| `flowable-variable-service` | 6.4.2 | facenter |
| `flowable-variable-service-api` | 6.4.2 | facenter |
| `flowable5-compatibility` | 6.4.2 | facenter |
| `flowable5-engine` | 6.4.2 | facenter |
| `flowable5-spring` | 6.4.2 | facenter |
| `flowable5-spring-compatibility` | 6.4.2 | facenter |
| `freemarker` | 2.3.28 | info、facenter |
| `groovy` | 2.4.5-indy、2.5.14 | 全部 7 个 |
| `jgraphx` | 1.10.4.1 | facenter |
| `ognl` | 3.1.26 | 全部 7 个 |
| `org.abego.treelayout.core` | 1.0.3 | bd、wm、qm、pp、eq、facenter |
| `ST4` | 4.3 | bd、wm、qm、pp、eq、facenter |
| `thymeleaf` | 3.0.12.RELEASE | 全部 7 个 |
| `thymeleaf-spring4` | 3.0.2.RELEASE | 全部 7 个 |
| `unbescape` | 1.1.6.RELEASE | 全部 7 个 |
| `velocity` | 1.5 | 全部 7 个 |
| `velocity-engine-core` | 2.3 | info、facenter |
| `velocity-tools` | 2.0 | 全部 7 个 |

### 对外集成（SOAP、SAP、钉钉、短信、邮件）（35 种）

**新系统处理：** 收敛：HTTP 统一用 Spring 自带客户端；SOAP 只留在旧接口兼容适配器里；SAP JCo 只留在 SAP 适配器里

| 库 | 版本 | 出现在 |
|---|---|---|
| `activation` | 1.1 | 全部 7 个 |
| `alibabacloud-gateway-spi` | 0.0.1 | info |
| `aliyun-java-sdk-core` | 4.5.10 | info、eq、facenter |
| `axis` | 1.4 | 全部 7 个 |
| `commons-discovery` | 0.5 | 全部 7 个 |
| `commons-email` | 1.5 | facenter |
| `credentials-java` | 0.3.3 | info |
| `dysmsapi20170525` | 3.0.0 | info |
| `endpoint-util` | 0.0.7 | info |
| `FastInfoset` | 1.2.12 | info |
| `istack-commons-runtime` | 2.16、3.0.12 | 全部 7 个 |
| `jakarta.activation` | 1.2.2 | 全部 7 个 |
| `jakarta.activation-api` | 1.2.2 | 全部 7 个 |
| `jakarta.mail` | 1.6.7 | info、facenter |
| `jakarta.xml.bind-api` | 2.3.3 | 全部 7 个 |
| `javax.activation-api` | 1.2.0 | info、eq、facenter |
| `javax.mail` | 1.5.0 | 全部 7 个 |
| `javax.ws.rs-api` | 2.0、2.1.1 | 全部 7 个 |
| `jaxb-api` | 2.3.1 | info、eq、facenter |
| `jaxb-core` | 2.2.7 | info |
| `jaxb-impl` | 2.2.7 | info |
| `jaxb-runtime` | 2.3.4 | 全部 7 个 |
| `jersey-apache-client4` | 1.19.1 | 全部 7 个 |
| `jersey-client` | 1.19.1 | 全部 7 个 |
| `jersey-core` | 1.19.1 | 全部 7 个 |
| `jsr173_api` | 1.0 | info |
| `jsr311-api` | 1.1.1 | 全部 7 个 |
| `openapiutil` | 0.2.1 | info |
| `taobao-sdk-java-auto_1479188381469` | 20210528 | info、eq、facenter |
| `tea` | 1.4.2 | info |
| `tea-openapi` | 0.3.4 | info |
| `tea-util` | 0.2.22 | info |
| `tea-xml` | 0.1.6 | info |
| `txw2` | 2.3.4 | 全部 7 个 |
| `wsdl4j` | 1.6.3 | 全部 7 个 |

### JSON 处理（22 种）

**新系统处理：** 旧系统用了 8 种，新系统只用 Jackson

| 库 | 版本 | 出现在 |
|---|---|---|
| `accessors-smart` | 2.3.1 | 全部 7 个 |
| `android-json` | 0.0.20131108.vaadin1 | 全部 7 个 |
| `converter-moshi` | 2.5.0、2.8.1 | info、eq、facenter |
| `fastjson` | 1.2.68、1.2.83 | 全部 7 个 |
| `gson` | 2.8.7 | 全部 7 个 |
| `jackson-annotations` | 2.11.4 | 全部 7 个 |
| `jackson-core` | 2.11.1、2.11.4 | 全部 7 个 |
| `jackson-databind` | 2.11.1、2.11.4 | 全部 7 个 |
| `jackson-dataformat-cbor` | 2.11.4 | 全部 7 个 |
| `jackson-dataformat-smile` | 2.11.4 | 全部 7 个 |
| `jackson-dataformat-yaml` | 2.11.4 | 全部 7 个 |
| `jackson-datatype-hppc` | 2.11.4 | facenter |
| `jackson-datatype-jdk8` | 2.11.4 | 全部 7 个 |
| `jackson-datatype-joda` | 2.11.4 | facenter |
| `jackson-datatype-json-org` | 2.11.4 | facenter |
| `jackson-datatype-jsr310` | 2.11.4 | 全部 7 个 |
| `jackson-module-parameter-names` | 2.11.4 | 全部 7 个 |
| `javax.json` | 1.0.4 | bd、wm、qm、pp、eq、facenter |
| `json` | 20211205 | 全部 7 个 |
| `json-path` | 2.4.0 | 全部 7 个 |
| `json-smart` | 2.3.1 | 全部 7 个 |
| `moshi` | 1.5.0、1.8.0 | info、eq、facenter |

### HTTP 客户端与网络（28 种）

**新系统处理：** 旧系统用了多种，新系统只用 Spring 自带客户端

| 库 | 版本 | 出现在 |
|---|---|---|
| `commons-httpclient` | 3.1 | facenter |
| `httpasyncclient` | 4.1.4 | 全部 7 个 |
| `httpclient` | 4.5.13、4.5.7 | 全部 7 个 |
| `httpcore` | 4.4.14 | 全部 7 个 |
| `httpcore-nio` | 4.4.14 | 全部 7 个 |
| `httpmime` | 4.5.13 | facenter |
| `logging-interceptor` | 3.14.9 | info、eq、facenter |
| `netty-all` | 4.1.65.Final | 全部 7 个 |
| `netty-buffer` | 4.1.65.Final | 全部 7 个 |
| `netty-codec` | 4.1.65.Final | 全部 7 个 |
| `netty-codec-http` | 4.1.65.Final | facenter |
| `netty-codec-http2` | 4.1.65.Final | facenter |
| `netty-codec-socks` | 4.1.65.Final | facenter |
| `netty-common` | 4.1.65.Final | 全部 7 个 |
| `netty-handler` | 4.1.65.Final | 全部 7 个 |
| `netty-handler-proxy` | 4.1.65.Final | facenter |
| `netty-resolver` | 4.1.65.Final | 全部 7 个 |
| `netty-transport` | 4.1.65.Final | 全部 7 个 |
| `netty-transport-native-epoll` | 4.1.65.Final-linux-x86_64 | facenter |
| `netty-transport-native-unix-common` | 4.1.65.Final | facenter |
| `nio-multipart-parser` | 1.1.0 | facenter |
| `nio-stream-storage` | 1.1.3 | facenter |
| `okhttp` | 3.14.9 | info、eq、facenter |
| `okio` | 1.17.2 | info、eq、facenter |
| `reactive-streams` | 1.0.3 | 全部 7 个 |
| `reactor-core` | 3.3.17.RELEASE | 全部 7 个 |
| `reactor-netty` | 0.9.20.RELEASE | facenter |
| `retrofit` | 2.5.0、2.8.1 | info、eq、facenter |

### Excel、文档与 XML（22 种）

**新系统处理：** Excel 只保留一个库（Apache POI，大批量导出时再评估 Apache Fesod）

| 库 | 版本 | 出现在 |
|---|---|---|
| `commons-compress` | 1.19、1.21 | 全部 7 个 |
| `commons-csv` | 1.8 | 全部 7 个 |
| `core` | 3.3.0 | 全部 7 个 |
| `curvesapi` | 1.06 | 全部 7 个 |
| `dom4j` | 1.1、2.0.3 | 全部 7 个 |
| `easyexcel` | 3.3.2 | 全部 7 个 |
| `easyexcel-core` | 3.3.2 | 全部 7 个 |
| `easyexcel-support` | 3.3.2 | 全部 7 个 |
| `jai-imageio-core` | 1.3.1 | 全部 7 个 |
| `javase` | 3.3.0 | 全部 7 个 |
| `jsoup` | 1.16.1 | info、facenter |
| `poi` | 4.1.2 | 全部 7 个 |
| `poi-ooxml` | 4.1.2 | 全部 7 个 |
| `poi-ooxml-schemas` | 4.1.2 | 全部 7 个 |
| `Saxon-HE` | 9.9.1-2 | 全部 7 个 |
| `SparseBitSet` | 1.2 | 全部 7 个 |
| `thumbnailator` | 0.4.8 | pp |
| `xercesImpl` | 2.12.0、2.9.1 | 全部 7 个 |
| `xml-apis` | 1.3.04、1.4.01 | 全部 7 个 |
| `xmlbeans` | 3.1.0 | 全部 7 个 |
| `xz` | 1.8 | 全部 7 个 |
| `zip4j` | 2.6.1 | facenter |

### 日志与监控（17 种）

**新系统处理：** 统一用 Logback 加 Micrometer

| 库 | 版本 | 出现在 |
|---|---|---|
| `commons-logging` | 1.1.1、1.2 | 全部 7 个 |
| `jboss-logging` | 3.4.2.Final | 全部 7 个 |
| `jcl-over-slf4j` | 1.7.30 | 全部 7 个 |
| `jul-to-slf4j` | 1.7.30 | 全部 7 个 |
| `log4j` | 1.2.17 | 全部 7 个 |
| `log4j-api` | 2.13.3 | 全部 7 个 |
| `log4j-to-slf4j` | 2.13.3 | 全部 7 个 |
| `logback-classic` | 1.2.3 | 全部 7 个 |
| `logback-core` | 1.2.3 | 全部 7 个 |
| `micrometer-core` | 1.5.14 | 全部 7 个 |
| `micrometer-registry-prometheus` | 1.5.14 | 全部 7 个 |
| `simpleclient` | 0.5.0 | 全部 7 个 |
| `simpleclient_common` | 0.8.1 | 全部 7 个 |
| `slf4j-api` | 1.7.30 | 全部 7 个 |
| `spring-boot-actuator` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-actuator-autoconfigure` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-starter-actuator` | 2.3.12.RELEASE | 全部 7 个 |

### Spring 基础框架与 Web 容器（53 种）

**新系统处理：** 升级到 Spring Boot 4 系列

| 库 | 版本 | 出现在 |
|---|---|---|
| `aopalliance` | 1.0 | bd、wm、qm、pp、eq、facenter |
| `asm` | 4.2、7.2 | 全部 7 个 |
| `aspectjrt` | 1.9.6 | 全部 7 个 |
| `aspectjweaver` | 1.9.6 | 全部 7 个 |
| `byte-buddy` | 1.10.22 | 全部 7 个 |
| `byte-buddy-agent` | 1.10.22 | 全部 7 个 |
| `cglib` | 3.1 | bd、wm、qm、pp、eq、facenter |
| `classmate` | 1.5.1 | 全部 7 个 |
| `hibernate-validator` | 6.1.7.Final | 全部 7 个 |
| `jakarta.annotation-api` | 1.3.5 | 全部 7 个 |
| `jakarta.el` | 3.0.3 | 全部 7 个 |
| `jakarta.validation-api` | 2.0.2 | 全部 7 个 |
| `javaee-api` | 7.0 | 全部 7 个 |
| `javassist` | 3.28.0-GA | 全部 7 个 |
| `javax.annotation-api` | 1.3.2 | 全部 7 个 |
| `javax.inject` | 1 | 全部 7 个 |
| `javax.servlet-api` | 4.0.1 | wm、qm、info、pp、eq、facenter |
| `jstl` | 1.2 | wm、qm、info、pp、eq、facenter |
| `objenesis` | 3.4 | 全部 7 个 |
| `snakeyaml` | 1.26 | 全部 7 个 |
| `spring-aop` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-beans` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-boot` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-autoconfigure` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-jarmode-layertools` | 2.5.0 | wm、qm、info、pp、facenter |
| `spring-boot-starter` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-starter-aop` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-starter-cache` | 2.3.12.RELEASE | facenter |
| `spring-boot-starter-json` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-starter-logging` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-starter-mail` | 2.3.12.RELEASE | info、facenter |
| `spring-boot-starter-reactor-netty` | 2.3.12.RELEASE | facenter |
| `spring-boot-starter-tomcat` | 2.3.12.RELEASE | bd |
| `spring-boot-starter-validation` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-starter-web` | 2.3.12.RELEASE | 全部 7 个 |
| `spring-boot-starter-webflux` | 2.3.12.RELEASE | facenter |
| `spring-context` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-context-support` | 1.0.10、1.0.8、5.2.15.RELEASE | 全部 7 个 |
| `spring-core` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-data-commons` | 2.3.9.RELEASE | 全部 7 个 |
| `spring-expression` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-jcl` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-messaging` | 5.2.15.RELEASE | qm、pp、eq、facenter |
| `spring-oxm` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-retry` | 1.2.5.RELEASE | qm、pp、eq、facenter |
| `spring-web` | 5.2.15.RELEASE | 全部 7 个 |
| `spring-webflux` | 5.2.15.RELEASE | facenter |
| `spring-webmvc` | 5.2.15.RELEASE | 全部 7 个 |
| `tomcat-annotations-api` | 9.0.46 | wm、qm、info、pp、eq、facenter |
| `tomcat-embed-core` | 9.0.46 | 全部 7 个 |
| `tomcat-embed-el` | 9.0.46 | wm、qm、info、pp、eq、facenter |
| `tomcat-embed-jasper` | 9.0.46 | wm、qm、info、pp、eq、facenter |
| `tomcat-embed-websocket` | 9.0.46 | bd |

### 通用工具库（29 种）

**新系统处理：** 大幅收敛：优先用 JDK 自带能力，只保留少量 Apache Commons

| 库 | 版本 | 出现在 |
|---|---|---|
| `checker-qual` | 3.5.0 | 全部 7 个 |
| `commons-beanutils` | 1.9.3、1.9.4 | 全部 7 个 |
| `commons-codec` | 1.14 | 全部 7 个 |
| `commons-collections` | 3.2.1、3.2.2 | 全部 7 个 |
| `commons-collections4` | 4.2、4.4 | 全部 7 个 |
| `commons-configuration` | 1.8 | 全部 7 个 |
| `commons-fileupload` | 1.3.1、1.4 | 全部 7 个 |
| `commons-io` | 2.11.0、2.2、2.4、2.5 | 全部 7 个 |
| `commons-lang` | 2.6 | 全部 7 个 |
| `commons-lang3` | 3.12.0 | 全部 7 个 |
| `commons-math3` | 3.6.1 | 全部 7 个 |
| `config` | 1.2.1 | bd、wm、qm、pp、eq、facenter |
| `error_prone_annotations` | 2.3.4 | 全部 7 个 |
| `failureaccess` | 1.0.1 | 全部 7 个 |
| `guava` | 30.0-jre | 全部 7 个 |
| `hutool-all` | 5.4.2 | wm、qm、info、pp、eq、facenter |
| `icu4j` | 61.1、63.1 | 全部 7 个 |
| `ini4j` | 0.5.4 | info、eq、facenter |
| `j2objc-annotations` | 1.3 | 全部 7 个 |
| `java-uuid-generator` | 3.2.0 | facenter |
| `jna` | 4.5.1 | 全部 7 个 |
| `joda-time` | 2.10.3、2.10.4 | 全部 7 个 |
| `jodd-util` | 6.3.0 | 全部 7 个 |
| `jopt-simple` | 5.0.2 | 全部 7 个 |
| `jsr305` | 3.0.1、3.0.2 | 全部 7 个 |
| `listenablefuture` | 9999.0-empty-to-avoid-conflict-with-guava | 全部 7 个 |
| `lombok` | 1.18.20 | 全部 7 个 |
| `protobuf-java` | 3.11.4、3.14.0 | 全部 7 个 |
| `remark` | 1.0.0 | info |

## 二、前端（Vue 2 管理端）

- 共 16 个 `package.json`，声明了 54 个运行依赖和 40 个开发依赖；还有 `element-ui`、`axios`、`vue-i18n` 这类运行时必需的库被错写成了开发依赖。
- 只看平台主应用（`wpf-ui/projects/main`），实际安装的包就有 1,284 个，占用 683 MB。

| 包 | 版本 | 类型 |
|---|---|---|
| `@antv/layout` | ^0.3.23 | 运行 |
| `@babel/plugin-proposal-nullish-coalescing-operator` | ^7.16.7 | 运行 |
| `@babel/plugin-proposal-optional-chaining` | ^7.16.7 | 运行 |
| `@claviska/jquery-minicolors` | ^2.3.6 | 运行 |
| `@commitlint/cli` | ^17.0.3 | 开发 |
| `@commitlint/config-conventional` | ^17.0.3 | 开发 |
| `@logicflow/core` | 1.2.0-alpha.16、^1.2.9 | 运行 |
| `@logicflow/extension` | 1.2.0-next.1、^1.2.9 | 运行 |
| `@logicflow/layout` | ^1.2.0-alpha.16 | 运行 |
| `@monaco-editor/loader` | ^1.2.0 | 运行 |
| `@popperjs/core` | ^2.11.2 | 运行 |
| `@vue/cli-plugin-babel` | ^5.0.9、~4.5.0 | 运行 |
| `@vue/cli-plugin-eslint` | ~4.5.0 | 开发 |
| `@vue/cli-service` | ^5.0.9、~4.5.0 | 开发 |
| `@vue/composition-api` | ^1.2.4 | 开发 |
| `@wtto00/html2canvas` | ^1.4.3 | 运行 |
| `animate.css` | ^3.5.1 | 开发 |
| `async-validator` | ^1.11.5 | 开发 |
| `axios` | ^0.23.0 | 开发 |
| `babel-eslint` | ^10.1.0 | 开发 |
| `babel-plugin-import` | ^1.13.6 | 运行 |
| `bootstrap` | ^5.1.3 | 运行 |
| `bpmn-js` | ^7.2.1 | 运行 |
| `bwip-js` | ^4.0.0 | 运行 |
| `canvg` | ^3.0.10 | 运行 |
| `codemirror` | ^5.65.15 | 运行 |
| `commitlint` | ^17.0.3 | 开发 |
| `compression-webpack-plugin` | ^6.1.1 | 开发 |
| `copy-webpack-plugin` | ^9.0.0 | 运行 |
| `core-js` | ^3.6.5 | 运行 |
| `diagram-js` | ^5.0.0 | 运行 |
| `echarts` | ^5.2.2 | 运行 |
| `element-theme` | ^2.0.1 | 开发 |
| `element-ui` | 2.15.6 | 开发 |
| `eslint` | ^8.19.0 | 开发 |
| `fastclick` | ^1.0.6 | 运行 |
| `file-loader` | ^6.2.0 | 开发 |
| `form-making` | ^1.2.10 | 开发 |
| `gridstack` | ^5.0.0 | 运行 |
| `highlight.js` | ^9.12.0 | 运行 |
| `husky` | ^8.0.1 | 开发 |
| `jquery` | ^3.6.0 | 开发 |
| `js-base64` | ^3.7.2 | 运行 |
| `js-cookie` | ^3.0.1 | 开发 |
| `jsbarcode` | ^3.11.5 | 运行 |
| `jsoneditor` | ^9.10.2 | 运行 |
| `jspdf` | ^2.5.1 | 运行 |
| `lodash` | ^4.17.21 | 运行 |
| `lodash-es` | ^4.17.21 | 运行 |
| `mathjs` | ^10.0.2 | 运行 |
| `mesui` | 0.6.195、0.6.205 | 运行 |
| `ml-matrix` | 6.10.2 | 运行 |
| `mockjs` | ^1.1.0 | 运行 |
| `moment` | ^2.29.1 | 开发 |
| `monaco-editor` | ^0.30.1 | 运行 |
| `monaco-editor-webpack-plugin` | ^6.0.0 | 运行 |
| `npm-run-all` | ^4.1.5 | 开发 |
| `pako` | ^2.0.4 | 运行 |
| `qiankun` | ^2.10.13、^2.6.3 | 运行 |
| `qrcodejs2` | 0.0.2 | 运行 |
| `qrcodejs2-fix` | 0.0.1 | 运行 |
| `qs` | ^6.10.1 | 开发 |
| `sass` | ^1.26.5、^1.98.0 | 开发 |
| `sass-loader` | ^13.3.3、^8.0.2 | 开发 |
| `shell-quote` | ^1.8.1 | 运行 |
| `socket.io-client` | ^4.5.1 | 运行 |
| `svg-sprite-loader` | ^6.0.9 | 开发 |
| `swiper` | ^8.0.7 | 开发 |
| `url-loader` | ^4.1.1 | 运行 |
| `util` | ^0.12.5 | 开发 |
| `vue` | ^2.6.11、^2.7.16 | 运行 |
| `vue-codemirror` | ^4.0.6 | 运行 |
| `vue-echarts` | 6.0.0、^6.0.0 | 运行 |
| `vue-fragment` | ^1.5.2 | 开发 |
| `vue-highlight.js` | ^3.1.0 | 运行 |
| `vue-i18n` | ^8.26.2 | 开发 |
| `vue-json-viewer` | ^2.2.22 | 运行 |
| `vue-quill-editor` | ^3.0.6 | 运行 |
| `vue-router` | ^3.5.2 | 运行 |
| `vue-splitpane` | ^1.0.6 | 运行 |
| `vue-template-compiler` | ^2.6.11、^2.7.16 | 开发 |
| `vue2-editor` | ^2.10.3 | 运行 |
| `vuepress` | ^1.9.7 | 开发 |
| `vuepress-plugin-demo-container` | ^0.2.0 | 开发 |
| `vuex` | ^3.6.2 | 运行 |
| `webpack` | ^4.41.31、^5.1.0 | 开发 |
| `xcrud` | 0.4.1 | 运行 |

## 三、手持端（HTML5+）

- 运行环境：DCloud HTML5+（5+ App），由 HBuilder 打包。
- 页面通过 `<script>` 标签直接引入以下库：`mui.min.js`（mui 3.7.2）、`vue.js`（Vue 2.5.16）、`mui.enterfocus.js`、`mui.picker.min.js`、`mui.poppicker.js`、`vconsole.min.js`。
- 同样的代码在 mes-pp-pda、wm-pda、qm-pad、mes-app 四个仓库里重复了多份。

## 四、需要在每台电脑上安装或额外采购的软件

| 软件 | 用途 | 新系统处理 |
|---|---|---|
| C-Lodop 打印客户端 | 每台打印电脑都要安装，浏览器通过本机 8000/18000 端口调用 | 取消：标签由服务端直接发到网络打印机；USB 打印机由一个小型本地打印代理（C#）处理 |
| FineReport | SPC 报表和部分打印 | 取消：使用内置报表；需要 BI 时由分析层对接 |
| Apache Superset | 仪表盘嵌入 | 取消：看板用 ECharts 内置实现 |
| OnlyOffice | 在线查看文档 | 可选，按项目需要再定 |
| FormMaking（商业表单设计器） | 低代码表单 | 取消，随低代码平台一起移除 |
