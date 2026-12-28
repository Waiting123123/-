# MyPetStore-admin

独立管理端使用 JDK 27、Spring Boot 4.1.2、Spring MVC、Thymeleaf、MyBatis-Plus 3.5.18、MySQL 和 Lombok。已接入管理员登录、控制台、权限拦截与退出，已开放两级分类和商品管理。

## 本机启动

1. 在 IDEA 中单独打开本目录的 pom.xml，使用 JDK 27。运行配置的工作目录设为本目录。
2. 两端共享 MyPetStore 数据库的七张表，启动时不建表、不导入数据，无需重复执行用户端 SQL。
3. 创建 config 目录，将 application-dev.example.yaml 复制为 config/application-dev.yaml，填入本地凭据。也可复制用户端已配置好的 application-dev.yaml。真实配置不提交，不放入 src/main/resources。
4. 运行 org.csu.mypetstore.admin.AdminApplication，或在本目录执行 ` .\mvnw.cmd spring-boot:run `。

打开 [后台登录页](http://127.0.0.1:8081/login)。使用课程 SQL 中的 admin 教学账号，密码见 02-schema-with-demo.sql 的教学说明。用户端在 8080 独立运行。默认环境为 dev，管理端会话 Cookie 为 PETSTORE_ADMIN_SESSION。登录后进入 /main，退出使用 POST /logout。登录、退出均校验 CSRF 令牌。受保护请求按会话中的管理员 ID 复核 store_user 角色和启用状态。控制台的未开放模块不提供操作入口。

## 分类管理

登录后进入 [分类管理](http://127.0.0.1:8081/categories)。按名称或编码搜索，按父子层级、排序值、ID 排列，默认每页 10 条。新增时父分类留空建立一级，或从一级行点击“新增二级”。编码全局唯一，同级名称唯一，编辑只可改名称和排序。删除前须确认，有子分类或商品引用时不能删除，下架商品也计入。

## 商品管理

[商品列表](http://127.0.0.1:8081/products) 支持按一级分类、二级分类、名称和上下架状态组合查询，默认每页 10 条。名称查询将百分号和下划线作为普通字符。新增时须选择二级分类，填写唯一 SKU、合法价格和非负初始库存。封面使用商城 images/ 下的站内相对路径，默认 images/logo.png。简介和描述按纯文本显示。

新增默认下架，在列表选择上架后商城刷新可见。编辑不写 SKU、库存或状态。编辑和上下架以当前版本为条件，成功后版本加一。发生冲突时返回 409，请重新打开商品列表核对最新资料。未提供商品删除、补货或后台订单操作。

### 前后台联调记录

在独立教学库副本中通过两个工程的 HTTP 页面新增库存为 5 的商品，默认下架时详情返回 404。修改单价为 19.90 后上架，商城搜索和详情均可访问。用户端购买 2 件后，旧编辑表单提交返回 409，库存保持 3，版本为 3。下架后详情返回 404，再次加购未产生购物车条目。

## 验证和打包

以下命令均在本目录运行。第一条只验证配置及模板，第二条额外检查实际数据库、七张表及连接时区，运行登录与权限测试，并构建可执行 JAR。ProductIT 验证商品筛选、字段校验、上下架和版本冲突，CategoryIT 验证分类约束与访问控制，AdminLoginIT 使用随机临时账号，测试结束后事务回滚，可能消耗自增编号。运行 JAR 时也要保持本目录为工作目录。

```powershell
.\mvnw.cmd "-Dtest=AdminApplicationTest" test
.\mvnw.cmd "-Dtest=AdminApplicationTest,AdminDatabaseIT,AdminLoginIT,CategoryIT,ProductIT" package
java -jar target/MyPetStore-admin-0.0.1-SNAPSHOT.jar
```
