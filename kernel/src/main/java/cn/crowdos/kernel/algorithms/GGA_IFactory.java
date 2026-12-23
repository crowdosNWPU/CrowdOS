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

import cn.crowdos.kernel.algorithms.GGA_I.GGA_I_Main;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.List;
import java.util.Map;

public class GGA_IFactory extends AbstractDistanceMatrixAlgoFactory {

    public GGA_IFactory(SystemResourceCollection resourceCollection) {
        super(resourceCollection);
    }

    @Override
    protected Map<Integer, List<Integer>> solve(
            int workerNum,
            int taskNum,
            double[][] distanceMatrix,
            double[][] taskDistanceMatrix,
            int[] p,
            int q
    ) {
        GGA_I_Main ggaI = new GGA_I_Main(workerNum, taskNum, distanceMatrix, taskDistanceMatrix, p, q);
        ggaI.taskAssign();
        return ggaI.getAssignMap();
    }
}
