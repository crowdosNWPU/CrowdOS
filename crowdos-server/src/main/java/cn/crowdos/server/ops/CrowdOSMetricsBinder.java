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
 * limitations under the License.
 */
package cn.crowdos.server.ops;

import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.service.LiveCrowdService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Micrometer {@link MeterBinder} exporting live CrowdOS business and operational metrics
 * to {@code /actuator/prometheus} and {@code /actuator/metrics}.
 *
 * <p>Uses {@link ObjectProvider} for {@link LiveCrowdService} so standalone WebMvc test
 * contexts without the full runtime service stay null-safe and resilient.</p>
 */
@Component
public class CrowdOSMetricsBinder implements MeterBinder {

    private final ObjectProvider<LiveCrowdService> liveServiceProvider;
    private final LiveCrowdService directLiveService;
    private final long binderStartedAtMillis = System.currentTimeMillis();
    private final List<Counter> rateLimitedCounters = new CopyOnWriteArrayList<>();
    private final AtomicLong localRateLimitedCount = new AtomicLong(0L);

    @Autowired
    public CrowdOSMetricsBinder(ObjectProvider<LiveCrowdService> liveServiceProvider) {
        this.liveServiceProvider = liveServiceProvider;
        this.directLiveService = null;
    }

    /**
     * Direct constructor for lightweight unit tests without a Spring {@link ObjectProvider}.
     *
     * @param liveService optional live crowd service instance
     */
    public CrowdOSMetricsBinder(LiveCrowdService liveService) {
        this.liveServiceProvider = null;
        this.directLiveService = liveService;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        if (registry == null) {
            return;
        }

        // FunctionCounters expose Prometheus *_total metrics cleanly under Prometheus Client 1.x
        FunctionCounter.builder("crowdos.tasks", this, CrowdOSMetricsBinder::totalTasks)
                .description("Total number of live tasks managed by CrowdOS")
                .register(registry);

        Gauge.builder("crowdos.tasks.active", this, CrowdOSMetricsBinder::activeTasks)
                .description("Number of currently active (non-completed) CrowdOS tasks")
                .register(registry);

        FunctionCounter.builder("crowdos.participants", this, CrowdOSMetricsBinder::totalParticipants)
                .description("Total number of registered human and virtual participants")
                .register(registry);

        Gauge.builder("crowdos.participants.human", this, CrowdOSMetricsBinder::humanParticipants)
                .description("Number of registered human field participants")
                .register(registry);

        FunctionCounter.builder("crowdos.submissions", this, CrowdOSMetricsBinder::totalSubmissions)
                .description("Total number of task submissions across all live workspaces")
                .register(registry);

        Gauge.builder("crowdos.uptime", this, CrowdOSMetricsBinder::uptimeSeconds)
                .baseUnit("seconds")
                .description("CrowdOS server runtime uptime in seconds")
                .register(registry);

        Counter rateLimited = Counter.builder("crowdos.rate.limited")
                .description("Total HTTP requests rejected with status 429 by CrowdOS API rate limiting")
                .register(registry);
        rateLimitedCounters.add(rateLimited);
    }

    /**
     * Increments {@code crowdos_rate_limited_total} whenever {@link ApiRateLimitFilter}
     * rejects a request with HTTP {@code 429 Too Many Requests}.
     */
    public void recordRateLimited() {
        localRateLimitedCount.incrementAndGet();
        for (Counter counter : rateLimitedCounters) {
            counter.increment();
        }
    }

    /**
     * Returns the total number of rate-limited requests observed by this binder instance.
     *
     * @return cumulative rate-limited request count
     */
    public long getRateLimitedCount() {
        return localRateLimitedCount.get();
    }

    private LiveCrowdService resolveLiveService() {
        if (directLiveService != null) {
            return directLiveService;
        }
        if (liveServiceProvider == null) {
            return null;
        }
        try {
            return liveServiceProvider.getIfAvailable();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private SystemHealthResponse safeHealth() {
        LiveCrowdService service = resolveLiveService();
        if (service == null) {
            return null;
        }
        try {
            return service.getHealth();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private double totalTasks() {
        SystemHealthResponse health = safeHealth();
        return health == null ? 0.0 : Math.max(0.0, health.getTotalTasks());
    }

    private double activeTasks() {
        SystemHealthResponse health = safeHealth();
        return health == null ? 0.0 : Math.max(0.0, health.getActiveTasks());
    }

    private double totalParticipants() {
        SystemHealthResponse health = safeHealth();
        return health == null ? 0.0 : Math.max(0.0, health.getTotalParticipants());
    }

    private double humanParticipants() {
        SystemHealthResponse health = safeHealth();
        return health == null ? 0.0 : Math.max(0.0, health.getHumanParticipants());
    }

    private double totalSubmissions() {
        LiveCrowdService service = resolveLiveService();
        if (service == null) {
            return 0.0;
        }
        try {
            List<LiveTaskView> tasks = service.listTasks("all");
            if (tasks == null || tasks.isEmpty()) {
                return 0.0;
            }
            long total = 0L;
            for (LiveTaskView task : tasks) {
                if (task != null && task.getSubmissionCount() > 0) {
                    total += task.getSubmissionCount();
                }
            }
            return (double) total;
        } catch (RuntimeException ex) {
            return 0.0;
        }
    }

    private double uptimeSeconds() {
        SystemHealthResponse health = safeHealth();
        if (health != null && health.getUptimeMillis() >= 0L) {
            return health.getUptimeMillis() / 1000.0;
        }
        long elapsedMs = Math.max(0L, System.currentTimeMillis() - binderStartedAtMillis);
        return elapsedMs / 1000.0;
    }
}
