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
package cn.crowdos.kernel.resource;

import cn.crowdos.kernel.constraint.Condition;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public abstract class AbstractParticipant implements Participant {

    private static final Map<Class<?>, Map<Class<? extends Condition>, Field>> ABILITY_FIELD_CACHE =
            new ConcurrentHashMap<>();

    protected ParticipantStatus status;

    @Override
    public ParticipantStatus getStatus() {
        return status;
    }

    @Override
    public void setStatus(ParticipantStatus status) {
        this.status = status;
    }

    /**
     * Checks whether this participant possesses a non-null {@link Condition} ability of the given type.
     *
     * <p>By default, discovers fields annotated with {@link ability} whose type implements {@link Condition}
     * (scanning this class and its superclasses, cached per class). Subclasses may still override this method
     * for custom behavior.</p>
     *
     * @param conditionClass expected condition class
     * @return {@code true} if a matching non-null ability exists
     */
    @Override
    public boolean hasAbility(Class<? extends Condition> conditionClass) {
        return getAbility(conditionClass) != null;
    }

    /**
     * Retrieves the {@link Condition} ability of the given type from fields annotated with {@link ability}.
     *
     * <p>Subclasses may still override this method for custom lookup logic.</p>
     *
     * @param conditionClass expected condition class
     * @return matching {@link Condition} value, or {@code null} if unavailable
     */
    @Override
    public Condition getAbility(Class<? extends Condition> conditionClass) {
        if (conditionClass == null) {
            return null;
        }
        Map<Class<? extends Condition>, Field> fields = getAbilityFields(getClass());
        Field exact = fields.get(conditionClass);
        if (exact != null) {
            return readConditionField(exact);
        }
        for (Map.Entry<Class<? extends Condition>, Field> entry : fields.entrySet()) {
            if (conditionClass.isAssignableFrom(entry.getKey())) {
                Condition value = readConditionField(entry.getValue());
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private Condition readConditionField(Field field) {
        try {
            Object value = field.get(this);
            return (value instanceof Condition) ? (Condition) value : null;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Failed to access @ability field: " + field.getName(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Class<? extends Condition>, Field> getAbilityFields(Class<?> clazz) {
        return ABILITY_FIELD_CACHE.computeIfAbsent(clazz, cls -> {
            Map<Class<? extends Condition>, Field> found = new LinkedHashMap<>();
            Class<?> current = cls;
            while (current != null && current != Object.class) {
                for (Field field : current.getDeclaredFields()) {
                    if (field.isAnnotationPresent(ability.class)
                            && Condition.class.isAssignableFrom(field.getType())) {
                        field.setAccessible(true);
                        Class<? extends Condition> condType = (Class<? extends Condition>) field.getType();
                        found.putIfAbsent(condType, field);
                    }
                }
                current = current.getSuperclass();
            }
            return Collections.unmodifiableMap(found);
        });
    }

    @Override
    public boolean available() {
        return status == ParticipantStatus.AVAILABLE;
    }
}
