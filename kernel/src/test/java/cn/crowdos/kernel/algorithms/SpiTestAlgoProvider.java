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
package cn.crowdos.kernel.algorithms;

import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.resource.ParticipantPool;

import java.util.Collections;
import java.util.List;

/**
 * Test SPI provider verifying automatic discovery via {@code META-INF/services}.
 */
public class SpiTestAlgoProvider implements AlgoFactoryProvider {

    public static final String ALGO_NAME = "SpiFirstOnly";

    @Override
    public String getName() {
        return ALGO_NAME;
    }

    @Override
    public AlgoFactory create(SystemResourceCollection resourceCollection) {
        return new AlgoFactoryAdapter(resourceCollection) {
            @Override
            public TaskAssignmentAlgo getTaskAssignmentAlgo() {
                return task -> {
                    ParticipantPool pool = resourceCollection
                            .getResourceHandler(ParticipantPool.class)
                            .getResourceView();
                    for (Participant participant : pool) {
                        if (participant.available() && task.canAssignTo(participant)) {
                            return Collections.singletonList(participant);
                        }
                    }
                    return Collections.emptyList();
                };
            }
        };
    }
}
