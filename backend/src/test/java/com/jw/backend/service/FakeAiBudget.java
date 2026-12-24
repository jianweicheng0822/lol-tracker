package com.jw.backend.service;

import java.util.HashMap;
import java.util.Map;

/** Counts in memory; every call is on the same day. */
class FakeAiBudget extends AiBudget {

    private final Map<String, Integer> calls = new HashMap<>();

    FakeAiBudget() {
        super(null);
    }

    @Override
    public boolean tryReserve(String feature, int dailyLimit, int monthlyLimit) {
        int used = calls.getOrDefault(feature, 0);
        if (used >= dailyLimit || used >= monthlyLimit) return false;
        calls.put(feature, used + 1);
        return true;
    }
}
