# DOM 管控服务

Spring Boot 4.2.1 / Java 27 / MySQL 8.4 / Flyway。当前实现 M3 能力操作核心、
通用资源清理与 `authorized_keys.set/remove` 能力；完整行为、接口与验证边界见
`../docs/implementation.md`。

```bash
export JAVA_HOME=/path/to/jdk-27
export PATH="$JAVA_HOME/bin:$PATH"
export DOM_DB_PASSWORD='<database password>'
./mvnw spring-boot:run
./mvnw test
```

数据库默认 `jdbc:mysql://127.0.0.1:3307/dom`，可用 `DOM_DB_URL` 覆盖；
`DOM_DB_USER` 默认 `dom`，`DOM_DB_PASSWORD` 没有默认值。
首次启动的一次性 setup token 默认写到 `data/setup-token`，可用
`DOM_SETUP_TOKEN_FILE` 覆盖。
