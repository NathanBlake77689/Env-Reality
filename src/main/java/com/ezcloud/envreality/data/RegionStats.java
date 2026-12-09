package com.ezcloud.envreality.data;

public final class RegionStats {
    public long blocksBroken, blocksPlaced, entitiesKilled, cropsHarvested;
    public long treesCut, saplingsPlanted, wildlifeKilled, wildlifeBorn, oresMined, pollutionCleaned;
    public double treeHealth = 100.0, wildlifeHealth = 100.0, pollutionHealth = 100.0;
    public long ecosystemUpdatedAt;

    public void add(RegionStats other) {
        blocksBroken += other.blocksBroken; blocksPlaced += other.blocksPlaced;
        entitiesKilled += other.entitiesKilled; cropsHarvested += other.cropsHarvested;
        treesCut += other.treesCut; saplingsPlanted += other.saplingsPlanted;
        wildlifeKilled += other.wildlifeKilled; wildlifeBorn += other.wildlifeBorn;
        oresMined += other.oresMined;
        pollutionCleaned += other.pollutionCleaned;
        treeHealth = other.treeHealth;
        wildlifeHealth = other.wildlifeHealth;
        pollutionHealth = other.pollutionHealth;
        ecosystemUpdatedAt = other.ecosystemUpdatedAt;
    }

    public RegionStats copy() {
        RegionStats s = new RegionStats();
        s.blocksBroken = blocksBroken; s.blocksPlaced = blocksPlaced;
        s.entitiesKilled = entitiesKilled; s.cropsHarvested = cropsHarvested;
        s.treesCut = treesCut; s.saplingsPlanted = saplingsPlanted;
        s.wildlifeKilled = wildlifeKilled; s.wildlifeBorn = wildlifeBorn;
        s.oresMined = oresMined;
        s.pollutionCleaned = pollutionCleaned;
        s.treeHealth = treeHealth; s.wildlifeHealth = wildlifeHealth; s.pollutionHealth = pollutionHealth;
        s.ecosystemUpdatedAt = ecosystemUpdatedAt;
        return s;
    }

    public long total() { return blocksBroken + blocksPlaced + entitiesKilled + cropsHarvested; }

    public void clearActivityCounts() {
        blocksBroken = 0;
        blocksPlaced = 0;
        entitiesKilled = 0;
        cropsHarvested = 0;
        treesCut = 0;
        saplingsPlanted = 0;
        wildlifeKilled = 0;
        wildlifeBorn = 0;
        oresMined = 0;
        pollutionCleaned = 0;
    }
}