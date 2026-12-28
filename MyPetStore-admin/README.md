# MyPetStore-admin

独立管理端使用 JDK 27、Spring Boot 4.1.2、Spring MVC、Thymeleaf、MyBatis-Plus 3.5.18、MySQL 和 Lombok。已接入管理员登录、控制台、权限拦截与退出，未开放具体管理业务。

## 本机启动

1. 在 IDEA 中单独打开本目录的 pom.xml，使用 JDK 27。运行配置的工作目录设为本目录。
2. 两端共享 MyPetStore 数据库的七张表，启动时不建表、不导入数据，无需重复执行用户端 SQL。
3. 创建 config 目录，将 application-dev.example.yaml 复制为 config/application-dev.yaml，填入本地凭据。也可复制用户端已配置好的 application-dev.yaml。真实配置不提交，不放入 src/main/resources。
4. 运行 org.csu.mypetstore.admin.AdminApplication，或在本目录执行 ` .\mvnw.cmd spring-boot:run `。

打开 [后台登录页](http://127.0.0.1:8081/login)。使用课程 SQL 中的 admin 教学账号，密码见 02-schema-with-demo.sql 的教学说明。用户端在 8080 独立运行。默认环境为 dev，管理端会话 Cookie 为 PETSTORE_ADMIN_SESSION。登录后进入 /main，退出使用 POST /logout。登录、退出均校验 CSRF 令牌。受保护请求按会话中的管理员 ID 复核 store_user 角色和启用状态。控制台的未开放模块不提供操作入口。

## 验证和打包

以下命令均在本目录运行。第一条只验证配置及模板，第二条额外检查实际数据库、七张表及连接时区，运行登录与权限测试，并构建可执行 JAR。AdminLoginIT 使用随机临时账号，测试结束后事务回滚，可能消耗自增编号。运行 JAR 时也要保持本目录为工作目录。

```powershell
.\mvnw.cmd "-Dtest=AdminApplicationTest" test
.\mvnw.cmd "-Dtest=AdminApplicationTest,AdminDatabaseIT,AdminLoginIT" package
java -jar target/MyPetStore-admin-0.0.1-SNAPSHOT.jar
```
