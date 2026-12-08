package com.ezcloud.envreality.data;

public record ServerChallenge(
        String runId,
        String definitionId,
        String type,
        int goal,
        int regionHealthTarget,
        int progress,
        long startedAt,
        long endsAt,
        String rewardCommand,
        Status status
) {
    public ServerChallenge withProgress(int value) {
        return new ServerChallenge(runId, definitionId, type, goal, regionHealthTarget, value, startedAt, endsAt,
                rewardCommand, status);
    }

    public ServerChallenge withStatus(Status value) {
        return new ServerChallenge(runId, definitionId, type, goal, regionHealthTarget, progress, startedAt, endsAt,
                rewardCommand, value);
    }

    public enum Status {
        ACTIVE, COMPLETED, EXPIRED
    }
}
