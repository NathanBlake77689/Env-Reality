package com.ezcloud.envreality.data;

import java.util.UUID;

public record MissionProgress(
        UUID playerId,
        String missionId,
        int progress,
        int restorationActions,
        boolean active,
        int completions,
        String scopeValue,
        int baselineTreeHealth,
        long startedAt
) {
}
