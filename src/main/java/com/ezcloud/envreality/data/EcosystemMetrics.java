package com.ezcloud.envreality.data;

public record EcosystemMetrics(int treeHealth, int wildlifeHealth, int pollutionHealth, Condition condition) {
    public static EcosystemMetrics from(RegionStats stats, boolean recovering) {
        int trees = percentage(stats.treeHealth);
        int wildlife = percentage(stats.wildlifeHealth);
        int pollution = percentage(stats.pollutionHealth);
        Condition condition;

        if (trees >= 80 && wildlife >= 80 && pollution >= 80) {
            condition = Condition.HEALTHY;
        } else if (recovering) {
            condition = Condition.RECOVERING;
        } else {
            condition = Condition.STRESSED;
        }

        return new EcosystemMetrics(trees, wildlife, pollution, condition);
    }

    private static int percentage(double value) {
        return (int) Math.round(Math.max(0.0, Math.min(100.0, value)));
    }

    public enum Condition {
        HEALTHY("Healthy"),
        STRESSED("Stressed"),
        RECOVERING("Recovering");

        private final String displayName;

        Condition(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }
}
