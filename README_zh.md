 [![license](https://img.shields.io/github/license/crowdosNWPU/CrowdOS)](https://www.apache.org/licenses/LICENSE-2.0) [![build](https://img.shields.io/github/actions/workflow/status/crowdosNWPU/CrowdOS/maven.yml)]()  [![issues](https://img.shields.io/github/issues/crowdosNWPU/CrowdOS)]()
 [![fork](https://img.shields.io/github/forks/crowdosNWPU/CrowdOS?style=social)]() [![stars](https://img.shields.io/github/stars/crowdosNWPU/CrowdOS?style=social)]()
 


![Logo](https://raw.githubusercontent.com/li-haoyang1/CrowdOS/master/src/site/resources/images/logo.jpg)
CrowdOS是一个无处不在的操作系统，用于[Crowdsoucring](https://en.wikipedia.org/wiki/Crowdsourcing)和[移动众包](https://en.wikipedia.org/wiki/Crowdsensing)，它可以同时处理多种类型的它可以同时处理多种类型的众包问题。

## 安装和入门

CrowdOS可在Maven中心获得。

如果你使用Maven或Gradle，请在你的构建脚本中添加一个具有以下坐标的依赖关系。
```xml
<dependencies>
    <dependency>
        <groupId>cn.crowdos</groupId>
        <artifactId>crowdos-kernel</artifactId>
        <version>1.0.4</version>
    </dependency>
</dependencies>
```

### 从源码构建、测试与一键启动实时平台

需要 **JDK 8+** 与 **Maven 3.6+**：

```bash
mvn clean test
mvn clean package

# 一条命令启动可运行的实时群智感知系统（无需安装 MySQL / Redis / Node.js）
java -jar crowdos-server/target/crowdos-server-1.0.4.jar
# 或使用快捷脚本 / Docker：
#   Windows: crowdos-server\bin\start-server.cmd
#   Linux/macOS: ./crowdos-server/bin/start-server.sh
#   Docker: docker compose up -d
```

启动后（约 2 秒）在浏览器访问：
- **调度中心控制台大屏**：`http://localhost:8080/`（4 步新手引导、11 算法热切换与论文卡片、离线 2D 画布 / 可选西工大 OSM 真实地图、TRO 质检、11 算法对比实验室与 Web AI 助手）
- **参与者 H5 采集端**：`http://localhost:8080/worker`（手机/浏览器上线接单、SSE 实时收单、数值/分类上报、麦克风环境音量 dB 采样与个人信誉收益追踪）
- **OpenAPI 3.0.3 接口描述**：`http://localhost:8080/api/v1/openapi.json`
你可以以任何方式使用CrowdOS提供的功能，但如果你想开发一个springboot应用程序。你只需要完成以下几个简单的步骤。
1. 你需要一个像这样的 _CrowdKernelComponent.java_，它是由Spring框架使用的。
```java
// CrowdKernelComponent.java
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import org.springframework.stereotype.Component;

@Component
public class CrowdKernelComponent {
    public CrowdKernel getKernel(){
        CrowdKernel kernel = Kernel.getKernel();
        if (!kernel.isInitialed())kernel.initial();
        return kernel;
    }
}
```
2. 你需要按照你的要求创建参与者类，你应该实现_Participant_接口。或者直接继承自 _AbstractParticipant_ 类。
```java
import cn.crowdos.kernel.constraint.Condition;
import cn.crowdos.kernel.wrapper.*;
import cn.crowdos.kernel.resource.*;
import com.fasterxml.jackson.annotation.JsonFormat;


public class User extends AbstractParticipant {

    @ability
    private IntegerCondition userId;

    @ability
    @JsonFormat(pattern = "yyyy.MM.dd")
    private DateCondition activeTime;
    
    //...
}
```
3. 你需要按照你的意愿创建任务类，你应该实现 _Task_ 接口或直接继承 _AbstractTask_ 类或我们提供的任何其他任务类。
```java
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.resource.SimpleTask;

import java.util.List;


public class Task extends SimpleTask {
    private int taskId;

    public Task(List<Constraint> constraints, TaskDistributionType taskDistributionType) {
        super(constraints, taskDistributionType);
    }
    
    // ...
}
```
4. 为了使用CrowdOS内核提供的功能，你应该首先注册参与者并提交任务。
```
// use 
crowdKernelComponent.getKernel().registerParticipant(user);
// and
crowdKernelComponent.getKernel().submitTask(task);
```
5. 做你想做的一切。

这是一个由CrowdOS驱动的Springboot应用程序的简单演示（[CrowdOS-demo](https://github.com/loyx/CrowdOS-demo)）。和[WeSense]()是一个实际运行的应用程序，它是基于CrowdOS的，你可以从安卓和IOS的应用程序商店中下载它。

## 获得帮助
如果你在使用CrowdOS时遇到任何问题，以下内容可能对你有帮助。
- 访问我们的网站[www.crowdos.cn](https://www.crowdos.cn/)。
- 查看[参考文档](https://crowdos.cn/crowdos_doc/public/apidocs/)。
- 或者给我们发电子邮件。_crowdos_nwpu@163.com_


## 报告问题
CrowdOS使用GitHub的集成问题跟踪系统来记录bug和功能请求。
如果你想提出一个问题，请遵循以下建议。
- 在你记录一个bug之前，请搜索问题追踪器，看看是否有人已经报告了这个问题。
- 如果该问题还不存在，请创建一个新的问题。
- 请在问题报告中提供尽可能多的信息。我们希望知道CrowdOS的版本。
  操作系统，以及你所使用的JVM版本。
- 如果你需要粘贴代码或包括堆栈跟踪，请使用Markdown。````在你的文本前后都要转义。
- 如果可能的话，尝试创建一个测试案例或项目来复制这个问题，并将其附加到问题中。
## 模块
**注：CrowdOS 2.0 已完整实现 `kernel`、`ALGO`、`DataService`、`SimulationSystem`、`crowdos-spring-boot-starter`、`crowdos-cli`、`crowdos-server` 与 `crowdos-plugin` 八大核心组件（支持 Java 8 + Maven 3.6+）。**
### Kernel
CrowdOS目标在于提升群智应用的构建效率，降低群智应用的使用门槛。目前CrowdOS使用CrowdOS Kernel和SpringBoot等Web框架快速开发基于群智感知功能的群智APP。一个使用CrowdOS Kernel开发的群智APP的框架图如下：  
![img1-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img1-1.png)
#### Kernel.constriaint与Kernel.resource
##### 1、设计逻辑
群智感知应用中关键的两个因素是任务与完成任务的参与者。在CrowdOS Kernel中任务被定义为包含一组**约束**（constraint包）条件的开发者自定义**任务**（resource包），参与者为包含一组能力的开发者自定义**参与者**（resource包）。
任务Task（实际情况为实现Task接口的程序员自定义实体类）通过方法canAssignTo()，检测该任务能否分配给某个参与者Participant（实际情况为实现Participant接口的程序员自定义实体类）。
每一个约束（实际情况为实现Constraint接口的程序员自定义实体类）通过方法satisfy()，检测某条件（实际情况为实现Condition接口的程序员自义定的实体类）是否满足自身要求。
任务能否分配给某个参与者的充分必要条件为：任务的所有约束（Constraint）条件都要被该参与者所具备的能力（Ability）满足（在目前的术语中，参与者的能力（Ability）与满足约束的条件（Condition）是同一个意思）。在具体实现中，方法canAssignTo()会做两个检查：
- 检查对于任务要求的某约束类型，该参与者是否具体满足该类型约束的能力。例如，任务要求在某一区域执行任务，此时需要坚持参与者是否提供了自己的GPS信息。
- 检查参与者所具有的某个能力，是否是能满足该约束的条件。例如，检查参与者的GPS位置信息是否在任务要求的范围内。
设计逻辑图如下所示:  
![img2-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img2-1.png)
##### 2、设计模式
constraint包与resource包中的类实现了一种Double Dispatch模式（双分派的另一个常用的实现是Visitor模式）。同时使用了一些反射技术优化了代码实现。具体类图如下：  
![img3-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img3-1.png)
##### 3、其他内容
constraint包中包含了构建任务的Constraint接口和构建参与者的Condition接口，并且提供了一部分实现简单实现。此外，在constraint.wrapper包中，提供了基础类型的Condition版本（此处的逻辑与JAVA包装类相同）。  
![img5-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img5-1.png)  
resource包中除过关键的Task和Participant接口外，还提供了对应的Abstract Class分别为AbstractTask和AbstractParticipant。当程序员开发自定义任务和参与者时，只要继承对应的抽象基类，而不必从实现基础接口开始（此处的设计逻辑与JAVA Container部分设计思路相同）。此外还提供了一些示例性的实体类。  
![img4-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img4-1.png)
#### Kernel.system
##### 1、设计逻辑
system包中的SystemResourceCollection管理了系统中的所有实体。目前，系统实体包括TaskPool、ParticipantPool、AlgoContainer和Schedule。系统实体需要继承Resource接口，实现getHandler()方法。出于对系统实体的保护，所有访问系统实体的操作都应该通过getHandler()方法，该方法返回某一个具体实体的处理句柄。其他包在访问系统实体时，必须通过实体句柄。系统实体句柄SystemResourceHandler<T>提供了两类访问方式：
- T getResourceView()：访问该实体的不可更改视图；
- T getResource()：访问该实体本身。
system包对其他包（或代码）做出了一个约定：当其他包（或其他代码）使用getResourceView()时，system包保证系统功能正常（例如，调度系统、任务池管理、参与者池管理等）；当使用getResource()时，system包不提供该保证。
基于system包提供的保证，其他包可以放心的通过系统实体句柄实现自己的功能。例如，在algorithms包中，算法的实现需要访问系统实体的各项信息，因此该包中所有操作仅可使用getResourceView()。
##### 2、设计模式
system包实现了一种类似于迭代模式的保证。具体的UML类图如下：  
![img6-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img6-1.png)
#### Kernel.algorithms
##### 1、设计逻辑
algorithms包定义了系统中所使用的群智感知相关算法，目前提供了任务分配、任务推荐和参与者选择算法接口。algorithms包实现了算法与系统流程的解耦。在实现algorithms包中算法的过程中，基于system包提供的保证，可以解耦算法流程与系统流程，确保系统流程的稳定运行。
##### 2、设计模式
algorithms包涉及的设计模式主要有两种，分别为：
- algorithms自身使用了工程模式。每一类算法工厂产出一类特定的算法实现。目前每个算法工厂需要分别实现任务分配、任务推荐和参与者选择算法；
- algorithms与Scheduler交互时，algorithms以模板模式的形式嵌入Scheduler。
algorithms包的UML类图如下：  
![img7-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img7-1.png)
##### 3、算法说明
algorithms包中提供了四种经典的任务分配算法，分别为T_Most、PT_Most、T_Random、GGA_I。四种算法对应的算法工厂均继承自算法适配器AlgoFactoryAdapter，每种算法都可支持但任务分配和多任务分配。
接口AlgoFactory定义了内核中使用的所有算法的接口，目前定义了三个功能：  
![img8-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img8-1.png)
算法适配器AlgoFactoryAdapter实现接口AlgoFactory，为系统提供了默认任务分配、任务推荐和参与者选择算法，若不进行算法选择，则系统提供其中的默认算法实现，具体算法的接入可通过继承算法适配器AlgoFactoryAdapter或空间距离矩阵工厂基类AbstractDistanceMatrixAlgoFactory实现。

##### 4、插件化扩展（动态注册与 Java SPI）
- **运行时动态注册**：调用 `kernel.registerAlgoFactory(name, factory)` 注册自定义算法，通过 `kernel.getRegisteredAlgorithms()` 查询全部可用算法并调用 `kernel.algoSelect(name)` 热切换；
- **Java SPI 自动发现**：外部模块只需实现 `cn.crowdos.kernel.algorithms.AlgoFactoryProvider` 并在 `META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` 中声明，内核初始化时将自动加载；
- **`@ability` 注解自动反射**：继承 `AbstractParticipant` 并在 `Condition` 字段标注 `@ability` 即可自动支持能力查询。
- 详细扩展示例请参阅 [插件与扩展开发指南](docs/PLUGIN_GUIDE.md)。
#### CrowdKernel系统接口与实现
##### 1、1.CrowdKernel接口
接口CrowdKernel定义了程序员与内核功能交互的接口。目前CrowdKernel定义了如下功能：  
![img9-1.png](https://github.com/crowdosNWPU/CrowdOS/blob/main/src/site/resources/images/img9-1.png)
### ALGO（`crowdos-aaas` — 顶刊论文算法库与算法即服务）
已内置并基于 Java SPI 自动注册 **6 项西工大群智计算顶刊/顶会论文算法**（均附 `@PaperReference` 元数据，开箱即用）：

| 算法注册名（SPI） | 对应代表论文与出处 | 核心能力 |
|---|---|---|
| `STCorrelatedMTA` | Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu (*IEEE TMC 2019*) | 时空相关性两阶段异构多任务分配与质量-预算局部优化 |
| `CompactDAG` | Liang Wang, Zhiwen Yu, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang (*IEEE TMC 2022*) | 基于 `DependenceConstraint` 的 DAG 任务图拓扑分层与紧凑调度 |
| `OnlineMultiSkill` | Lei Han, Zhiwen Yu, Zhiyong Yu, Liang Wang, Houchun Yin, Bin Guo (*IEEE TMC 2023*) | 在线到达异构多技能任务匹配与最小协作团队组建 |
| `RobustTA` | Liang Wang, Zhiwen Yu, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, Bin Guo (*IEEE TMC 2023*) | 工人履约不确定性下的次模可靠度冗余鲁棒分配 |
| `TaskMe` | Yan Liu, Bin Guo, Yang Wang, Wenle Wu, Zhiwen Yu, Daqing Zhang (*ACM UbiComp 2016*) | 同时实现参与者选择与 FPMT/MPMT 双模式多任务分配 |
| `PrivacyTruthfulAuction` | Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li (*IEEE TMC 2023*) | 面向不可信平台的隐私保护单调反向拍卖与临界值真实定价 |

同时提供 `AlgorithmCatalog` 算法目录查询与 Spring Boot REST 服务（`GET /api/v1/algorithms`、`POST /api/v1/assign`、`POST /api/v1/auction/settle`）。

### DataService（`crowdos-dataservice` — TRO 任务结果质量优化与持久化）
- **持久化仓储**：提供 `TaskRepository` / `ParticipantRepository` / `SubmissionRepository` 接口，自带线程安全内存实现与零外部数据库依赖的原子写 JSON 文件持久化实现；
- **TRO 真值发现与质量评估**：内置 `MajorityVotingEvaluator`（分类多数投票）、`WeightedTruthDiscoveryEvaluator`（迭代加权真值发现）与 `OutlierFilteredMeanEvaluator`（Median+MAD / IQR 恶意离群过滤）；
- **质量→信誉自动回流**：`QualityFeedbackService` 自动将质量分反馈给 `CredibilityBasedIncentive` 升降参与者信誉并派发 `KernelEventBus` 事件；
- **传感器流水线**：`SensorPipelineService` 支持设备传感器数据校验、异常过滤与时间窗聚合统计。

### SimulationSystem（`crowdos-simsys` — 离散仿真与多算法基准评测）
- **场景生成与导入**：内置 `SyntheticScenarioGenerator`（含 `CAMPUS_MCS`、`MULTI_SKILL`、`DAG_WORKFLOW`、`ROBUST_STRESS`、`CLUSTERED_HOTSPOTS` 5 套确定性预设）、`CsvScenarioLoader` 与 `JsonScenarioIO`；
- **离散时间步仿真**：`SimulationEngine` 统一通过 `CrowdKernel` 与 SPI 驱动全部算法，支持动态到达/超时、DAG 依赖解锁、蒙特卡洛工人履约爽约模拟，并可接入 `DataService` TRO 评估真值 MAE；
- **一键基准对比与导出**：`BenchmarkRunner` + `ReportExporter` 支持横向评测全部 11 个内置与论文算法，一键导出论文级 Markdown / CSV / JSON 对比报告。

### CrowdOS Spring Boot Starter、CLI / Agent 与 AI 插件生态
- **`crowdos-spring-boot-starter`**：Spring Boot 2.x 零配置自动装配 Starter（通过 `crowdos.*` 配置默认算法、内存/JSON 持久化仓储与可选模块）及第三方 SPI 插件辅助工具 `CrowdOSPluginSupport`。
- **`crowdos-cli`**（可执行 Fat JAR：`crowdos-cli/target/crowdos-cli-1.0.4.jar`，配 `crowdos-cli/bin/crowdos.cmd` / `crowdos` 启动脚本）：
  - **确定性命令行**：支持 `algo list --papers`、`sim generate`、`task assign`、`sim benchmark`、`data quality` 与 `plugin scaffold`（一键生成外部 SPI 插件工程）；
  - **交互式智能体（`crowdos agent`）**：支持离线中英文意图规划或对接任意 OpenAI 兼容模型，并借鉴团队 **AAMAS 2026 *MeCo*** 论文思想内置 `TaskMemoStore` 相似任务记忆复用；
  - **Stdio MCP Server（`crowdos mcp`）**：暴露 6 个标准 JSON-RPC 2.0 MCP 工具供外部 AI 客户端调用。
- **`crowdos-server`（开箱即用的实时群智感知系统）**：单 Fat JAR 内嵌 Spring Boot 服务端（`crowdos-server/target/crowdos-server-1.0.4.jar`，附 `crowdos-server/bin/start-server.{cmd,sh}`、`Dockerfile` 与 `docker-compose.yml`）：
  - **全生命周期实时调度与重启恢复**：提供完整 `/api/v1/*` REST、`/api/v1/events/stream` SSE 实时推流与 `/api/v1/openapi.json`，兼容全部 11 种内置及顶刊算法，并以原子 JSON 文件持久化状态、重启自动恢复。
  - **零构建双角色 Web 端**：内嵌调度中心控制台大屏（`/`，含 4 步交互引导与一键演示、2D 空间画布 + 可选西工大 OSM 真实地图、TRO 质检与信誉榜、11 算法 SVG 对比实验室、Web AI 助手）与手机/浏览器采集端（`/worker`，含 SSE 实时收单与麦克风 dB 采样）。
  - **虚实混合人群引擎**：支持一键加载 5 套演示预设、注入带可靠度与恶意比例的虚拟工人并按步推进，与真实浏览器参与者同台协同运行。
- **`crowdos-plugin`**：标准 Antigravity / AI Agent 插件包（含 `plugin.json`、`mcp_config.json`、`skills/crowdos/SKILL.md`、`agents/crowdos-researcher.md`、`rules/AGENTS.md` 与一键安装脚本），详见 [crowdos-plugin/README.md](crowdos-plugin/README.md)。


## 引导
[www.crowdos.cn](https://www.crowdos.cn/)网站包含了CrowdOS的一些细节信息。
## 许可证
CrowdOS项目是根据[Apache License](https://www.apache.org/licenses/LICENSE-2.0)的2.0版本发布的。
