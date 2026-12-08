package com.ezcloud.envreality.data;

import java.util.UUID;

public record ChallengeContribution(UUID playerId, String playerName, int contribution) {
}
