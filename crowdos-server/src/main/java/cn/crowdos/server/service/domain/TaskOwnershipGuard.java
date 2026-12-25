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
package cn.crowdos.server.service.domain;

import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.UserRole;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;

/**
 * Service-layer resource ownership and anti-self-claim guard for Milestone 15 bilateral
 * crowdsourcing governance.
 */
public final class TaskOwnershipGuard {

    private TaskOwnershipGuard() {
    }

    /**
     * Returns {@code true} when {@code actor} is {@code null} (unauthenticated local demo mode)
     * or holds the {@code ADMIN} role.
     */
    public static boolean isAdminOrLocalDemo(UserAccountView actor) {
        if (actor == null) {
            return true;
        }
        return UserRole.fromString(actor.getRole(), null) == UserRole.ADMIN;
    }

    /**
     * Enforces that {@code actor} is either {@code ADMIN} (or local demo without auth user) or
     * the creator of {@code task}. Throws HTTP 403 ({@code FORBIDDEN_NOT_OWNER}) otherwise.
     */
    public static void assertCanManageTask(LiveTask task, UserAccountView actor) {
        if (task == null || isAdminOrLocalDemo(actor)) {
            return;
        }
        String actorUserId = actor.getUserId();
        String creatorUserId = task.getCreatorUserId();
        if (actorUserId != null
                && !actorUserId.trim().isEmpty()
                && creatorUserId != null
                && creatorUserId.trim().equals(actorUserId.trim())) {
            return;
        }
        throw new V183GovernanceModels.ApiStatusException(
                403,
                V183GovernanceModels.CODE_FORBIDDEN_NOT_OWNER,
                "仅任务发布者本人或系统管理员可执行此操作 / Only the task creator or an ADMIN may manage task "
                        + task.getId()
        );
    }

    /**
     * Enforces that {@code actor} is {@code ADMIN}, {@code REVIEWER}, unauthenticated local demo,
     * or the task's creator ({@code MEMBER}). Throws HTTP 403 ({@code FORBIDDEN_NOT_OWNER}) otherwise.
     */
    public static void assertCanReviewTask(LiveTask task, UserAccountView actor) {
        if (task == null || isAdminOrLocalDemo(actor)) {
            return;
        }
        if (UserRole.fromString(actor.getRole(), null) == UserRole.REVIEWER) {
            return;
        }
        assertCanManageTask(task, actor);
    }

    /**
     * Enforces that {@code actor} is {@code ADMIN} (or unauthenticated local demo mode).
     * Throws HTTP 403 ({@code ADMIN_REQUIRED}) for any authenticated non-ADMIN caller.
     */
    public static void assertAdmin(UserAccountView actor, String actionDescription) {
        if (isAdminOrLocalDemo(actor)) {
            return;
        }
        String detail = (actionDescription == null || actionDescription.trim().isEmpty())
                ? "this operation"
                : actionDescription.trim();
        throw new V183GovernanceModels.ApiStatusException(
                403,
                V183GovernanceModels.CODE_ADMIN_REQUIRED,
                "仅系统管理员可执行该操作 / Only ADMIN is permitted to " + detail
        );
    }

    /**
     * Prevents bilateral task publishers from claiming their own tasks (anti-self-claim / self-review).
     * Throws HTTP 400 ({@code SELF_CLAIM_FORBIDDEN}) when {@code task.creatorUserId} matches either
     * the authenticated caller {@code actorUserId} or the claiming participant's {@code userId}.
     */
    public static void assertNotSelfClaim(LiveTask task, LiveParticipant worker, String actorUserId) {
        if (task == null) {
            return;
        }
        String creatorUserId = task.getCreatorUserId();
        if (creatorUserId == null || creatorUserId.trim().isEmpty()) {
            return;
        }
        String cleanCreator = creatorUserId.trim();
        boolean matchesActor = actorUserId != null
                && !actorUserId.trim().isEmpty()
                && cleanCreator.equals(actorUserId.trim());
        boolean matchesWorker = worker != null
                && worker.getUserId() != null
                && !worker.getUserId().trim().isEmpty()
                && cleanCreator.equals(worker.getUserId().trim());
        if (matchesActor || matchesWorker) {
            throw new V183GovernanceModels.ApiStatusException(
                    400,
                    V183GovernanceModels.CODE_SELF_CLAIM_FORBIDDEN,
                    "禁止领取自己发布的任务（防自接自审）/ Cannot self-claim a task created by yourself ("
                            + task.getId() + ")"
            );
        }
    }
}
