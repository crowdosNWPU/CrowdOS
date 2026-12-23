# CrowdOS 内核插件与扩展开发指南

本文档面向希望基于 **CrowdOS Kernel（Java 8+）** 扩展自定义参与者能力、约束条件或任务调度算法的开发者。

---

## 1. 本地构建与运行测试

环境要求：**JDK 8+**、**Apache Maven 3.6+**。

```bash
# 运行全部 JUnit 5 单元测试
mvn clean test

# 全模块打包校验（与 GitHub Actions CI 一致）
mvn clean package
```

---

## 2. 使用 `@ability` 注解零样板定义参与者

从重构版本开始，`AbstractParticipant` 内置了带类级缓存的 `@ability` 注解反射发现机制。你只需在字段上标注 `@ability` 并使用 `Condition` 实现类（如 `Coordinate`、`DateCondition`、`IntegerCondition` 等），无需再手动编写 `hasAbility()` 和 `getAbility()` 样板代码（仍支持子类按需覆写）：

```java
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.ability;
import cn.crowdos.kernel.wrapper.DateCondition;
import cn.crowdos.kernel.wrapper.IntegerCondition;

public class CampusWorker extends AbstractParticipant {

    @ability
    private final Coordinate location;

    @ability
    private final DateCondition activeTime;

    @ability
    private final IntegerCondition skillLevel;

    public CampusWorker(Coordinate location, DateCondition activeTime, IntegerCondition skillLevel) {
        this.location = location;
        this.activeTime = activeTime;
        this.skillLevel = skillLevel;
        this.status = ParticipantStatus.AVAILABLE;
    }
}
```

> **约束校验语义**：`AbstractTask.canAssignTo(Participant)` 采用严格双重检查——只有当参与者**具备**任务所需的全部能力类型，且每个能力值均满足对应 `Constraint.satisfy(...)` 时，才返回 `true`。

---

## 3. 扩展自定义调度算法（3 种方式）

CrowdOS 内核内置 5 个算法：`DefaultAlgo`、`PTMost`、`T_Most`、`T_Random`、`GGA_I`。可通过 `kernel.getRegisteredAlgorithms()` 查看全部已注册算法，通过 `kernel.getActiveAlgorithm()` 查看当前激活算法。

### 方式一：运行时动态注册（最快捷）

继承 `AlgoFactoryAdapter`（只需覆写你想定制的算法接口，其余自动沿用默认实现），调用 `kernel.registerAlgoFactory(...)` 即可生效：

```java
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.system.resource.ParticipantPool;

import java.util.Collections;

CrowdKernel kernel = Kernel.getKernel();
kernel.initial();

AlgoFactory firstAvailableFactory = new AlgoFactoryAdapter(kernel.getSystemResourceCollection()) {
    @Override
    public TaskAssignmentAlgo getTaskAssignmentAlgo() {
        return task -> {
            ParticipantPool pool = resourceCollection
                    .getResourceHandler(ParticipantPool.class)
                    .getResourceView();
            for (Participant p : pool) {
                if (p.available() && task.canAssignTo(p)) {
                    return Collections.singletonList(p);
                }
            }
            return Collections.emptyList();
        };
    }
};

kernel.registerAlgoFactory("FirstAvailable", firstAvailableFactory);
kernel.algoSelect("FirstAvailable");
```

### 方式二：继承 `AbstractDistanceMatrixAlgoFactory`（适合空间距离矩阵类算法）

如果你的任务分配算法基于“工人-任务距离矩阵”和“任务-任务距离矩阵”求解（如贪心、遗传算法、拍卖/匹配算法），可直接继承 `AbstractDistanceMatrixAlgoFactory`，基类会自动完成 `POIConstraint` 提取、可用候选人过滤、欧氏距离矩阵（`Coordinate.distanceTo`）构建、可行容量 `q` 计算以及结果索引回填，你只需专注实现 `solve(...)`：

```java
import cn.crowdos.kernel.algorithms.AbstractDistanceMatrixAlgoFactory;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.*;

public class NearestGreedyFactory extends AbstractDistanceMatrixAlgoFactory {

    public NearestGreedyFactory(SystemResourceCollection resourceCollection) {
        super(resourceCollection);
    }

    @Override
    protected Map<Integer, List<Integer>> solve(
            int workerNum, int taskNum,
            double[][] distanceMatrix, double[][] taskDistanceMatrix,
            int[] p, int q) {
        Map<Integer, List<Integer>> result = new HashMap<>();
        for (int t = 0; t < taskNum; t++) {
            int bestWorker = 0;
            double minDist = Double.MAX_VALUE;
            for (int w = 0; w < workerNum; w++) {
                if (distanceMatrix[w][t] < minDist) {
                    minDist = distanceMatrix[w][t];
                    bestWorker = w;
                }
            }
            result.computeIfAbsent(bestWorker, k -> new ArrayList<>()).add(t);
        }
        return result;
    }
}
```

### 方式三：外部 Jar 通过 Java SPI 自动注册（零侵入插件）

如果你想将算法打包成独立 Maven 模块或外部 Jar，不修改 CrowdOS 任何一行代码即可自动被内核加载：

1. 实现 `cn.crowdos.kernel.algorithms.AlgoFactoryProvider`：

```java
package com.example.crowdos.plugin;

import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;
import cn.crowdos.kernel.system.SystemResourceCollection;

public class MyAlgoProvider implements AlgoFactoryProvider {
    @Override
    public String getName() {
        return "MyCustomAlgo";
    }

    @Override
    public AlgoFactory create(SystemResourceCollection resourceCollection) {
        return new NearestGreedyFactory(resourceCollection);
    }
}
```

2. 在插件项目的 `src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` 文件中写入实现类全限定名：

```text
com.example.crowdos.plugin.MyAlgoProvider
```

3. 将插件 Jar 放入应用 classpath，调用 `kernel.initial()` 后内核会自动通过 `ServiceLoader` 发现并注册 `"MyCustomAlgo"`，直接调用 `kernel.algoSelect("MyCustomAlgo")` 即可切换。

---

## 4. 扩展自定义约束与条件

1. 实现 `Condition` 接口（或直接使用 `cn.crowdos.kernel.wrapper.*` 下的基础类型包装类）；
2. 实现 `Constraint` 接口，在 `getConditionClass()` 中返回对应 `Condition` 类型，在 `satisfy(Condition)` 中编写校验逻辑，并通过 `decomposer()` 提供任务分解能力（不可分解时可使用 `IndecomposableDecomposerGenerator`）；
3. 构造 `SimpleTask` 或自定义 `AbstractTask` 子类时将新约束传入 `constraints` 列表即可自动接入内核调度流程。
