package com.ezcloud.envreality.data;

import java.util.UUID;

public record RegionalReputation(UUID playerId, String regionKey, int score) {
}
