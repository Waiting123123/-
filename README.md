# MyPetStore-SSM

《软件开发架构平台》课程实验项目。每轮功能变更通过 Git 提交保留版本，便于查看开发过程。

[实验一双端验收记录](docs/实验一验收.md) 包含 AC-01 至 AC-34、V01 至 V18、数据库结果、修复说明与复测命令。

## 工程入口

- 仓库根目录是用户端，端口 8080。
- [MyPetStore-admin](MyPetStore-admin/README.md) 是独立 Maven 工程，端口 8081，拥有自己的启动类和会话配置。两端直接访问同一 MyPetStore 数据库。后台维护的分类会在商城首页重新加载时显示。教学分类按父编码加 _PETS 或 _SUPPLIES 识别类型，其他二级分类按自身 ID 查询。

## 当前功能

- Spring Boot 4.1.2、Spring MVC、Thymeleaf、MyBatis-Plus 3.5.18 和 MySQL 驱动集成。
- 接入老师原型的欢迎页和首页：`/`、`/index` 返回 `index` 模板，`/main` 返回 `Main` 模板；首页已通过 HomeService 读取数据库。
- `User` 实体映射 `store_user`，`UserMapper` 提供基础数据访问。
- `UserService` 按用户名查询，只读取并返回用户展示所需的五个字段，不读取密码散列。
- `/demo` 返回 UTF-8 文本；`/demo/user` 返回 JSON；`/demo/user/page` 渲染用户查询页面。
- 用户查询演示接口仅在 `dev` 环境启用，登录后只可查询本人，默认用户名为 `alice`，查询其他用户或不存在的账号返回 404。
- `UserServiceTest` 覆盖 DTO 转换、空结果和数据库访问异常原样抛出。
- `HomeService` 复用 `CategoryMapper`、`ProductMapper` 提供首页取数，由 ProductController 传入 Main 模板。

## 用户端登录与退出

在 [登录页](http://localhost:8080/login) 使用教学账号 alice 或 bob，密码见教学 SQL 的账号说明。仅启用的 CUSTOMER 可登录。成功后更换会话并返回站内浏览页。首页、列表和详情显示当前账号的显示名，可通过退出按钮结束会话。游客仍可浏览商品。游客访问购物车或订单时先登录。

用户端使用 PETSTORE_USER_SESSION，登录和退出均要求 POST 和会话 CSRF 令牌。LoginIntegrationTest 通过 MockMvc 与本机只读教学库验证账号限制、导航、会话更新和退出。测试依赖原有教学账号及其初始密码。

## 本地运行

1. 安装并配置 JDK 27，确保 `JAVA_HOME` 指向有效 JDK。项目包含 Maven Wrapper，无需单独安装 Maven。
2. 准备 MySQL 服务端（当前开发环境使用 MySQL 8.4），默认连接 `localhost:3306` 的 `MyPetStore` 数据库。
3. 将 `src/main/resources/application-dev.example.yaml` 复制为同目录的 `application-dev.yaml`，手动填写本机用户名及密码。实际开发配置已被 Git 忽略。
4. 如需初始化空库，手动选择 `src/main/resources/database/01-schema.sql`（仅表结构）或 `02-schema-with-demo.sql`（表结构及示例数据）之一执行。两份脚本不能依次执行；已有表时不要直接重跑。
5. 在 IDEA 中运行 `org.csu.mypetstore.MyPetstoreSsmApplication`，或在项目目录运行 `./mvnw spring-boot:run`（Windows 使用 `./mvnw.cmd spring-boot:run`）。

未显式指定其他环境时默认加载 `dev`。`spring.sql.init.mode=never`，应用启动不自动建表或导入示例数据。连接池为新连接设置会话时区 `+08:00`。

启动后可访问：

- 欢迎页：<http://localhost:8080/> 或 <http://localhost:8080/index>
- 商城首页：<http://localhost:8080/main>
- 文本演示：<http://localhost:8080/demo>
- 用户 JSON：<http://localhost:8080/demo/user?username=alice>
- 用户页面：<http://localhost:8080/demo/user/page?username=alice>
- 使用 bob 登录后查看本人：<http://localhost:8080/demo/user/page?username=bob>
- 不存在的用户：<http://localhost:8080/demo/user/page?username=not-exists>（预期 404）

用户演示需要先准备对应数据库及示例用户。两个用户查询演示入口仅允许登录后查看本人，查询其他账号与不存在的账号均返回 404。

## 个人中心与资料编辑（FR-U-03）

从“我的”进入[个人中心](http://127.0.0.1:8080/profile)。游客先登录，随后返回资料页。沿用 EditProfile 原型，只保留显示名称和联系方式。显示名称必填，最多 50 个字符。邮箱与手机号可留空，分别最多 100 和 30 个字符。手机号接受 7 至 15 位数字，可使用前导加号、空格与短横线。通过左侧“账户安全”进入修改密码页面。

用户编号来自登录会话。保存时校验表单令牌、字段白名单、用户角色、启用状态和登录版本。实际修改后更新当前会话的版本，其他浏览器的旧会话下次访问需要重新登录。资料保存不更新订单表。

运行 `.\mvnw.cmd "-Dtest=ProfileIntegrationTest,LoginIntegrationTest" test` 验证资料读写、登录跳转、越权和失效会话。另在临时教学库通过实际 HTTP 请求保存资料，核对当前登录仍有效，提交其他用户编号返回 403，其他用户资料与本人历史订单的收货人、电话和地址均保持不变。

欢迎页和首页模板位于 `src/main/resources/templates`，配套 CSS 和两页引用的 14 张图片位于 `src/main/resources/static`；链接使用 Thymeleaf URL 表达式，页面地址不带 `.html`。老师原型目录未修改。

首页的分类、搜索和选购入口均进入 `/category`。列表通过 GET 参数 categoryId、productType、keyword、sort、page 和 pageSize 保留查询条件。教学库二级分类按编码后缀 _PETS 和 _SUPPLIES 区分类型。默认每页 6 件，可传 1 至 50。首页和列表页通过商品 ID 进入 `/product?id=...`。缺失封面使用商城 Logo。

详情页示例 [犬用出行套装](http://localhost:8080/product?id=4)。分类路径可返回相应列表，相册按 sort_order、id 升序展示，缺相册时使用封面。售罄商品可浏览，下架商品返回 404。有库存时可在 1 至库存与 99 的较小值之间选择数量。游客登录返回商品详情后需再次确认加入。

## 购物车

[购物车](http://localhost:8080/cart) 读取当前账号的 cart_item。重复加购累加数量，每种最多 99 件且不超过库存，每车最多 20 种。修改后点击“更新数量”保存。改量和移除会核对条目归属与版本，旧页面提交后需核对最新数量。购物车不扣库存，退出后仍保留。下架、售罄和库存不足的条目计入导航数量，不计入有效商品金额。整车可用时点击“去结算”。

[结算确认](http://localhost:8080/checkout) 沿用购物车布局。填写收货人、联系电话、详细地址后点击“核对结算信息”。服务端重新读取整车并比对会话中最近一次确认的条目、数量、版本和价格。可在另一个标签页改量后回到旧页核对，预期提示重新确认。失效商品需先返回购物车处理。“仅核对结算信息”不写库。“提交订单”重新检查全车和收货信息，在一个事务内写入待支付订单和成交快照、扣库存并递增版本、清理本次条目。成功跳转 /orders/{id}，只允许本人查看。从待支付订单列表或详情点击“去付款”，进入 /orders/{id}/payment。教学模拟支付不涉及真实资金，只使用订单快照金额。模拟失败后可以重试或取消，模拟成功后转为待发货，详情显示 MOCK 凭证和首次支付时间。支付和取消共用订单行锁，重复支付不会更新凭证、时间或库存。

在订单列表或详情页点击待支付订单的“取消订单”，确认后通过 POST /orders/{id}/cancel 提交。服务端锁定本人订单并检查状态，记录取消时间，按商品 ID 升序恢复全部库存、递增版本，不改变上下架状态，不回填购物车。重复取消只提示已处理。

[我的订单](http://localhost:8080/orders) 只查询本人的订单，按创建时间、ID 倒序。status 支持 ALL、PENDING_PAYMENT、PAID、SHIPPED、COMPLETED、CANCELLED，orderNo 按完整订单号查询，page 默认 1，pageSize 默认 10（1 至 50）。详情展示成交快照与已有的模拟支付或状态时间，非本人及不存在的订单统一返回 403。使用 ./mvnw.cmd "-Dtest=OrderPageTest,OrderCancelTest,PaymentTest,CartIntegrationTest,LoginIntegrationTest" test 验证教学数据、下单跳转与访问隔离。

下单验证使用 CartIntegrationTest（事务回滚）。OrderRaceTest 会实际提交并修改测试数据，只能在独立副本运行。将课程 02-schema-with-demo.sql 中创建和选择数据库的两处 MyPetStore 改为全新库名 mp_order_test_ 加小写字母数字后缀后导入。设置 SPRING_DATASOURCE_URL 指向该副本，ORDER_RACE_TEST=true，运行 ./mvnw.cmd "-Dtest=OrderRaceTest" test。需要测试库触发器权限。测试覆盖同车并发、最后一件库存竞争、旧确认拒绝、清车故障回滚、重复并发取消、下架商品恢复及取消中途故障回滚与重试、并发重复支付及支付与取消竞争。

在已配置 dev 教学库的环境运行 `./mvnw.cmd "-Dtest=CartIntegrationTest" test`。测试按事务回滚，依赖原有教学商品和账号。

可在本地教学库运行 `./mvnw.cmd "-Dtest=ProductPageIntegrationTest,CategoryPageIntegrationTest,HomePageTest,HomePageIntegrationTest" test` 检查首页、商品列表和详情。集成测试使用 dev 只读事务，依赖原始教学分类和商品。

## 单元测试

在 IDEA 中单独运行 `UserServiceTest`，或执行：

```powershell
./mvnw.cmd "-Dtest=org.csu.mypetstore.service.UserServiceTest" test
```

该类使用 JUnit Jupiter 和 Mockito，模拟 `UserMapper` 并构造真实 `UserService`，不启动 Spring 或连接数据库。当前 3 项测试已通过 IDEA 运行；它们不验证真实 SQL、数据库连接、HTTP 请求或模板渲染。原 `contextLoads` 测试保留，未在本轮运行。

## 首页查询 Service

`HomeService` 使用构造器注入现有两个 Mapper，提供三个查询方法：

- `findCategoryNavigation()`：一次读取分类，按 `sort_order ASC, id ASC` 排序，返回 `CategoryNavigation` 两级导航；一级的 `parent_id` 为空，二级按所属一级组织，各级均保留查询顺序，无分类返回空列表。
- `findNewArrivals()`：仅查询 `ON_SALE`，按 `created_at DESC, id DESC` 排序，在数据库端 `LIMIT 3`。
- `findFeaturedProducts()`：仅查询 `ON_SALE`，按 `sort_order ASC, id ASC` 排序，在数据库端 `LIMIT 4`。

商品不足时返回实际数量，不填充或跨栏去重；上架零库存商品仍允许展示。数据库访问异常继续抛出，不能伪装成空列表。限额是代码中的固定值，不接收外部 SQL。首页使用 Thymeleaf 渲染两级分类、新品和精选。

单独运行首页 Service 单元测试：

```powershell
./mvnw.cmd "-Dtest=org.csu.mypetstore.service.HomeServiceTest" test
```

该测试模拟 Mapper，不启动 Spring、Web 服务或数据库；验证两级导航、查询条件/排序/限额、空结果、不足数量、跨栏重复以及异常继续抛出，不代替真实数据库查询及页面验收。本轮通过 Maven 单独运行 9 项测试，全部通过，构建成功。

HomePageTest 使用 MockMvc 验证正常、空数据和数据库异常三种渲染结果。HomePageIntegrationTest 使用 dev 教学库和只读事务，要求已有分类 102 和足够展示两个栏目的上架商品。

## Mapper 数据库集成测试

`CatalogMapperIntegrationTest` 使用 `dev` 配置连接真实 MySQL，在无 Web 服务的 Spring 上下文中直接调用 `CategoryMapper.selectById(102L)` 和 `ProductMapper.selectById(4L)`，分别验证二级分类和商品字段映射，包括分类关系、`BigDecimal` 价格、库存、状态及 `LocalDateTime` 时间。

运行前需已有教学数据和正确的本地 `application-dev.yaml`：分类 102 为 `DOGS_SUPPLIES`，商品 4 为 `K9-LEASH-01`，价格 49.90、库存 80、状态 `ON_SALE`。测试使用只读事务，禁用 SQL 初始化，不插入、修改或清空数据；若教学数据已变更，断言可能失败，不应为通过测试自动重置数据库。

在 IDEA 中单独运行该测试类，或执行：

```powershell
./mvnw.cmd "-Dtest=org.csu.mypetstore.mapper.CatalogMapperIntegrationTest" test
```

当前通过 IDEA 实际运行 2 项测试，均通过，退出码为 0。这验证了本机 `dev` 数据库连接、Mapper 注册和这两条记录的读取映射，不验证写入、自增主键生成、商品查询业务或页面；未运行整个测试套件。

## 版本历史

仓库地址：<https://github.com/Waiting123123/->。

后续开发按 [实验一版本规划](docs/版本规划.md) 逐步推进：10 个必做里程碑，另列可选增强及实验二范围；计划中的版本不表示功能已完成。

每轮项目变更在适当检查后提交并推送到 `main`，具体变更及先后顺序见仓库提交历史。真实密码和本地环境配置不上传。

## 确认收货（FR-O-05）

用户登录后在[我的订单](http://127.0.0.1:8080/orders?status=SHIPPED)或详情中点击“确认收货”，核对订单号并确认后进入详情。该操作仅用于教学状态确认，不涉及物流签收。后台刷新订单管理即可按“已完成”筛选并核对完成时间。

POST /orders/{id}/confirm-receipt 使用登录会话中的用户 ID 和 CSRF 令牌。事务锁定本人订单，只有 SHIPPED 且完成时间为空时才能更新为 COMPLETED 并记录数据库时间。重复请求保留首次完成时间。

在独立教学库执行 OrderPageTest、ConfirmReceiptTest、PaymentTest、OrderCancelTest 和 OrderRaceTest，共 19 项通过。另通过两个用户会话同时确认同一笔经模拟支付、后台发货的订单。MySQL 观察到两个事务等待同一行，释放锁后仅一次成功。两秒后重试，首次完成时间未变。前后台均能按已完成查到该订单，详情完成时间一致，发货时间、支付信息、订单金额及商品库存和版本保持不变。

## 前后台错误页面验收

两端分别由 SiteErrorController 和 site-error.html 处理容器错误分派，保留业务页已有的表单校验、空状态、登录跳转和版本冲突提示。错误页不查询数据库，不输出异常详情或原始请求参数。用户端可返回首页或商品列表，管理端可返回控制台或登录页。

在两个工程目录分别执行 `.\mvnw.cmd "-Dtest=ErrorPageTest" test` 和 `.\mvnw.cmd "-Dtest=AdminErrorPageTest" test`。测试在随机端口使用真实 HTTP 请求，覆盖参数错误、表单令牌缺失、资源不存在和服务异常。500 通过测试替身抛出异常验证，不提供线上故障入口。另已通过 Chrome 检查商城 `/product?id=abc` 的 400 页面和后台直接访问 `/error` 的 404 页面。

## 普通用户登录状态

[后台用户管理](MyPetStore-admin/README.md#普通用户管理fr-a-07) 支持启用和禁用普通账号。两端使用同一 store_user 表，不需要新增字段。禁用后无法登录，旧会话在下一次访问时失效，重新启用后也须重新登录。后台管理员会话独立。

## 修改登录密码（FR-U-04）

登录后在“我的”中进入[账户安全](http://127.0.0.1:8080/profile/password)。输入当前密码并重复输入新密码。新密码须与原密码不同，长度为 8 至 32 个字符，UTF-8 编码最多 72 字节，至少包含字母、数字、符号中的两类，不含空白或控制字符。校验失败后须重新输入密码。

服务端根据会话识别用户，校验表单令牌和字段白名单，在事务中锁定启用的普通账号，使用 BCrypt 验证旧密码并保存新散列。改密时显式保留 updated_at，避免登录版本校验使其他浏览器退出。事务成功后仅当前会话失效，页面跳转至登录页。

运行 `.\mvnw.cmd "-Dtest=PasswordIntegrationTest,LoginIntegrationTest,ProfileIntegrationTest" test` 验证改密及权限边界。另在独立教学库中通过两个用户会话和一个管理员会话验证，旧密码被拒绝，新密码登录成功。同账号另一会话和管理端仍可正常访问，购物车数量及版本、订单状态、金额和收货信息均未变化。
