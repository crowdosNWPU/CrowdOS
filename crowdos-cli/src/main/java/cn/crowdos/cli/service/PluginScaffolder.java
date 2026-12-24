/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * imitations under the License.
 */
package cn.crowdos.cli.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Generates a complete, standalone Java 17 Maven SPI algorithm plugin project for CrowdOS,
 * including {@code pom.xml}, {@code @PaperReference}-annotated {@code AlgoFactory},
 * {@code AlgoFactoryProvider}, {@code META-INF/services} registration, and a JUnit 5 test class.
 */
public class PluginScaffolder {

    public static final String DEFAULT_PACKAGE = "cn.example.crowdos";
    private static final String CROWDOS_VERSION = "2.1.0";
    private static final Pattern VALID_CLASS_NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_]*$");
    private static final Pattern VALID_PACKAGE_NAME =
            Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)*$");

    private static final String APACHE_HEADER =
            "/*\n"
                    + " * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>\n"
                    + " * Licensed under the Apache License, Version 2.0 (the \"License\");\n"
                    + " * you may not use this file except in compliance with the License.\n"
                    + " * You may obtain a copy of the License at\n"
                    + " *\n"
                    + " *   http://www.apache.org/licenses/LICENSE-2.0\n"
                    + " *\n"
                    + " * Unless required by applicable law or agreed to in writing, software\n"
                    + " * distributed under the License is distributed on an \"AS IS\" BASIS,\n"
                    + " * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.\n"
                    + " * See the License for the specific language governing permissions and\n"
                    + " * imitations under the License.\n"
                    + " */\n";

    /**
     * Scaffolds a standalone CrowdOS SPI plugin Maven project under {@code outputDir}.
     *
     * @param algorithmName plugin algorithm name (must be a valid Java identifier prefix)
     * @param packageName   target Java package (defaults to {@link #DEFAULT_PACKAGE} if null/blank)
     * @param outputDir     destination project directory
     * @return {@link ScaffoldResult} describing generated files
     * @throws IOException if writing any file fails
     */
    public ScaffoldResult scaffold(String algorithmName, String packageName, Path outputDir) throws IOException {
        if (algorithmName == null || algorithmName.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        String cleanName = algorithmName.trim();
        if (!VALID_CLASS_NAME.matcher(cleanName).matches()) {
            throw new IllegalArgumentException(
                    "Invalid algorithm name '" + cleanName
                            + "': must start with a letter and contain only letters, digits, or underscores"
            );
        }
        String resolvedPackage = (packageName == null || packageName.trim().isEmpty())
                ? DEFAULT_PACKAGE
                : packageName.trim();
        if (!VALID_PACKAGE_NAME.matcher(resolvedPackage).matches()) {
            throw new IllegalArgumentException("Invalid Java package name: " + resolvedPackage);
        }
        if (outputDir == null) {
            throw new IllegalArgumentException("Output directory must not be null");
        }

        String classPrefix = Character.toUpperCase(cleanName.charAt(0)) + cleanName.substring(1);
        String factoryClassName = classPrefix + "AlgoFactory";
        String providerClassName = classPrefix + "AlgoFactoryProvider";
        String testClassName = classPrefix + "AlgoFactoryTest";
        String artifactId = toArtifactId(cleanName);
        String packagePath = resolvedPackage.replace('.', '/');

        Path root = outputDir.toAbsolutePath().normalize();
        Files.createDirectories(root);

        List<String> generatedFiles = new ArrayList<>();

        writeFile(root, "pom.xml", buildPomXml(resolvedPackage, artifactId, cleanName), generatedFiles);

        String factoryRel = "src/main/java/" + packagePath + "/" + factoryClassName + ".java";
        writeFile(root, factoryRel, buildFactoryJava(resolvedPackage, cleanName, factoryClassName), generatedFiles);

        String providerRel = "src/main/java/" + packagePath + "/" + providerClassName + ".java";
        writeFile(root, providerRel,
                buildProviderJava(resolvedPackage, cleanName, factoryClassName, providerClassName),
                generatedFiles);

        String spiRel = "src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider";
        writeFile(root, spiRel, resolvedPackage + "." + providerClassName + "\n", generatedFiles);

        String testRel = "src/test/java/" + packagePath + "/" + testClassName + ".java";
        writeFile(root, testRel, buildTestJava(resolvedPackage, cleanName, factoryClassName, testClassName), generatedFiles);

        writeFile(root, "README.md", buildReadme(cleanName, resolvedPackage, artifactId), generatedFiles);

        return new ScaffoldResult(cleanName, resolvedPackage, root.toString(), generatedFiles);
    }

    private static void writeFile(Path root, String relativePath, String content, List<String> generatedFiles)
            throws IOException {
        Path target = root.resolve(relativePath);
        Path parent = target.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(target, content.getBytes(StandardCharsets.UTF_8));
        generatedFiles.add(relativePath);
    }

    private static String toArtifactId(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0 && name.charAt(i - 1) != '_' && !Character.isUpperCase(name.charAt(i - 1))) {
                    sb.append('-');
                }
                sb.append(Character.toLowerCase(c));
            } else if (c == '_') {
                sb.append('-');
            } else {
                sb.append(Character.toLowerCase(c));
            }
        }
        return "crowdos-plugin-" + sb.toString().toLowerCase(Locale.ROOT);
    }

    private static String buildPomXml(String groupId, String artifactId, String algoName) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"\n"
                + "         xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                + "         xsi:schemaLocation=\"http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd\">\n"
                + "    <modelVersion>4.0.0</modelVersion>\n\n"
                + "    <groupId>" + groupId + "</groupId>\n"
                + "    <artifactId>" + artifactId + "</artifactId>\n"
                + "    <version>1.0.0-SNAPSHOT</version>\n"
                + "    <name>CrowdOS SPI Plugin - " + algoName + "</name>\n\n"
                + "    <properties>\n"
                + "        <maven.compiler.source>17</maven.compiler.source>\n"
                + "        <maven.compiler.target>17</maven.compiler.target>\n"
                + "        <maven.compiler.release>17</maven.compiler.release>\n"
                + "        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>\n"
                + "    </properties>\n\n"
                + "    <dependencies>\n"
                + "        <dependency>\n"
                + "            <groupId>cn.crowdos</groupId>\n"
                + "            <artifactId>crowdos-kernel</artifactId>\n"
                + "            <version>" + CROWDOS_VERSION + "</version>\n"
                + "        </dependency>\n"
                + "        <dependency>\n"
                + "            <groupId>org.junit.jupiter</groupId>\n"
                + "            <artifactId>junit-jupiter</artifactId>\n"
                + "            <version>5.10.5</version>\n"
                + "            <scope>test</scope>\n"
                + "        </dependency>\n"
                + "    </dependencies>\n\n"
                + "    <build>\n"
                + "        <plugins>\n"
                + "            <plugin>\n"
                + "                <groupId>org.apache.maven.plugins</groupId>\n"
                + "                <artifactId>maven-compiler-plugin</artifactId>\n"
                + "                <version>3.13.0</version>\n"
                + "                <configuration>\n"
                + "                    <release>17</release>\n"
                + "                </configuration>\n"
                + "            </plugin>\n"
                + "            <plugin>\n"
                + "                <groupId>org.apache.maven.plugins</groupId>\n"
                + "                <artifactId>maven-surefire-plugin</artifactId>\n"
                + "                <version>3.2.5</version>\n"
                + "            </plugin>\n"
                + "        </plugins>\n"
                + "    </build>\n"
                + "</project>\n";
    }

    private static String buildFactoryJava(String packageName, String algoName, String factoryClassName) {
        return APACHE_HEADER
                + "package " + packageName + ";\n\n"
                + "import cn.crowdos.kernel.algorithms.AbstractDistanceMatrixAlgoFactory;\n"
                + "import cn.crowdos.kernel.algorithms.PaperReference;\n"
                + "import cn.crowdos.kernel.system.SystemResourceCollection;\n\n"
                + "import java.util.ArrayList;\n"
                + "import java.util.HashMap;\n"
                + "import java.util.List;\n"
                + "import java.util.Map;\n\n"
                + "/**\n"
                + " * Custom CrowdOS scheduling algorithm factory for {@code " + algoName + "}.\n"
                + " */\n"
                + "@PaperReference(\n"
                + "        title = \"" + algoName + ": Custom Crowdsensing Task Assignment Algorithm\",\n"
                + "        authors = \"Your Name\",\n"
                + "        venue = \"Custom SPI Plugin\",\n"
                + "        year = 2026,\n"
                + "        category = \"Task Assignment\",\n"
                + "        summary = \"Nearest-feasible greedy baseline generated by CrowdOS CLI plugin scaffolder.\"\n"
                + ")\n"
                + "public class " + factoryClassName + " extends AbstractDistanceMatrixAlgoFactory {\n\n"
                + "    public " + factoryClassName + "(SystemResourceCollection resourceCollection) {\n"
                + "        super(resourceCollection);\n"
                + "    }\n\n"
                + "    @Override\n"
                + "    protected Map<Integer, List<Integer>> solve(\n"
                + "            int workerNum,\n"
                + "            int taskNum,\n"
                + "            double[][] distanceMatrix,\n"
                + "            double[][] taskDistanceMatrix,\n"
                + "            int[] p,\n"
                + "            int q) {\n"
                + "        Map<Integer, List<Integer>> result = new HashMap<>();\n"
                + "        if (workerNum <= 0 || taskNum <= 0) {\n"
                + "            return result;\n"
                + "        }\n"
                + "        int[] assignedCounts = new int[workerNum];\n"
                + "        int capacity = Math.max(1, q);\n"
                + "        for (int t = 0; t < taskNum; t++) {\n"
                + "            int bestWorker = -1;\n"
                + "            double minDistance = Double.POSITIVE_INFINITY;\n"
                + "            for (int w = 0; w < workerNum; w++) {\n"
                + "                if (assignedCounts[w] >= capacity) {\n"
                + "                    continue;\n"
                + "                }\n"
                + "                double dist = distanceMatrix[w][t];\n"
                + "                if (Double.isFinite(dist) && dist < minDistance) {\n"
                + "                    minDistance = dist;\n"
                + "                    bestWorker = w;\n"
                + "                }\n"
                + "            }\n"
                + "            if (bestWorker >= 0) {\n"
                + "                List<Integer> workerTasks = result.get(Integer.valueOf(bestWorker));\n"
                + "                if (workerTasks == null) {\n"
                + "                    workerTasks = new ArrayList<>();\n"
                + "                    result.put(Integer.valueOf(bestWorker), workerTasks);\n"
                + "                }\n"
                + "                workerTasks.add(Integer.valueOf(t));\n"
                + "                assignedCounts[bestWorker]++;\n"
                + "            }\n"
                + "        }\n"
                + "        return result;\n"
                + "    }\n"
                + "}\n";
    }

    private static String buildProviderJava(
            String packageName,
            String algoName,
            String factoryClassName,
            String providerClassName) {
        return APACHE_HEADER
                + "package " + packageName + ";\n\n"
                + "import cn.crowdos.kernel.algorithms.AlgoFactory;\n"
                + "import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;\n"
                + "import cn.crowdos.kernel.system.SystemResourceCollection;\n\n"
                + "/**\n"
                + " * Java SPI provider registering {@link " + factoryClassName + "} as {@code \"" + algoName + "\"}.\n"
                + " */\n"
                + "public class " + providerClassName + " implements AlgoFactoryProvider {\n\n"
                + "    public static final String ALGO_NAME = \"" + algoName + "\";\n\n"
                + "    @Override\n"
                + "    public String getName() {\n"
                + "        return ALGO_NAME;\n"
                + "    }\n\n"
                + "    @Override\n"
                + "    public AlgoFactory create(SystemResourceCollection resourceCollection) {\n"
                + "        return new " + factoryClassName + "(resourceCollection);\n"
                + "    }\n"
                + "}\n";
    }

    private static String buildTestJava(
            String packageName,
            String algoName,
            String factoryClassName,
            String testClassName) {
        return APACHE_HEADER
                + "package " + packageName + ";\n\n"
                + "import cn.crowdos.kernel.CrowdKernel;\n"
                + "import cn.crowdos.kernel.Kernel;\n"
                + "import cn.crowdos.kernel.algorithms.AlgorithmMetadata;\n"
                + "import cn.crowdos.kernel.constraint.Constraint;\n"
                + "import cn.crowdos.kernel.constraint.Coordinate;\n"
                + "import cn.crowdos.kernel.constraint.POIConstraint;\n"
                + "import cn.crowdos.kernel.resource.AbstractParticipant;\n"
                + "import cn.crowdos.kernel.resource.Participant;\n"
                + "import cn.crowdos.kernel.resource.SimpleTask;\n"
                + "import cn.crowdos.kernel.resource.Task;\n"
                + "import cn.crowdos.kernel.resource.ability;\n"
                + "import org.junit.jupiter.api.AfterEach;\n"
                + "import org.junit.jupiter.api.Test;\n\n"
                + "import java.util.ArrayList;\n"
                + "import java.util.Collections;\n"
                + "import java.util.List;\n\n"
                + "import static org.junit.jupiter.api.Assertions.assertEquals;\n"
                + "import static org.junit.jupiter.api.Assertions.assertFalse;\n"
                + "import static org.junit.jupiter.api.Assertions.assertNotNull;\n"
                + "import static org.junit.jupiter.api.Assertions.assertTrue;\n\n"
                + "class " + testClassName + " {\n\n"
                + "    static class DemoWorker extends AbstractParticipant {\n"
                + "        @ability\n"
                + "        private final Coordinate location;\n\n"
                + "        DemoWorker(double x, double y) {\n"
                + "            this.location = new Coordinate(x, y);\n"
                + "            this.status = ParticipantStatus.AVAILABLE;\n"
                + "        }\n"
                + "    }\n\n"
                + "    @AfterEach\n"
                + "    void tearDown() {\n"
                + "        Kernel.shutdown();\n"
                + "    }\n\n"
                + "    @Test\n"
                + "    void shouldAutoDiscoverAndAssignTasksViaSpi() {\n"
                + "        CrowdKernel kernel = Kernel.getKernel();\n"
                + "        kernel.initial();\n\n"
                + "        assertTrue(kernel.getRegisteredAlgorithms().contains(\"" + algoName + "\"));\n"
                + "        AlgorithmMetadata metadata = kernel.getAlgorithmMetadata(\"" + algoName + "\");\n"
                + "        assertNotNull(metadata);\n"
                + "        assertTrue(metadata.hasPaperReference());\n\n"
                + "        kernel.algoSelect(\"" + algoName + "\");\n"
                + "        assertEquals(\"" + algoName + "\", kernel.getActiveAlgorithm());\n\n"
                + "        DemoWorker near = new DemoWorker(1.0, 1.0);\n"
                + "        DemoWorker far = new DemoWorker(50.0, 50.0);\n"
                + "        kernel.registerParticipant(near);\n"
                + "        kernel.registerParticipant(far);\n\n"
                + "        Task task = new SimpleTask(\n"
                + "                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0.0, 0.0), 100.0)),\n"
                + "                Task.TaskDistributionType.ASSIGNMENT\n"
                + "        );\n"
                + "        kernel.submitTask(task);\n\n"
                + "        ArrayList<Task> tasks = new ArrayList<>();\n"
                + "        tasks.add(task);\n"
                + "        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);\n"
                + "        assertEquals(1, scheme.size());\n"
                + "        assertFalse(scheme.get(0).isEmpty());\n"
                + "        assertEquals(near, scheme.get(0).get(0));\n"
                + "    }\n"
                + "}\n";
    }

    private static String buildReadme(String algoName, String packageName, String artifactId) {
        return "# CrowdOS SPI Plugin: " + algoName + "\n\n"
                + "Generated by CrowdOS CLI v2.1.0 (JDK 17+).\n\n"
                + "- **Algorithm Name**: `" + algoName + "`\n"
                + "- **Package**: `" + packageName + "`\n"
                + "- **Artifact**: `" + artifactId + "`\n\n"
                + "## Build & Test\n\n"
                + "```bash\n"
                + "mvn test\n"
                + "mvn package\n"
                + "```\n\n"
                + "Drop the resulting JAR onto any CrowdOS classpath and `CrowdKernel.initial()` will auto-register `"
                + algoName + "` via Java SPI (`META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider`).\n";
    }
}
