package com.svenruppert.mcp.rest;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.DietaryProfile;

import java.util.concurrent.atomic.AtomicReference;

public final class ProfileRepository implements HasLogger {

    private final AtomicReference<DietaryProfile> profile = new AtomicReference<>();

    public DietaryProfile get() {
        return profile.get();
    }

    public DietaryProfile replace(DietaryProfile next) {
        profile.set(next);
        logger().info("Dietary profile replaced: diet={} allergies={} medical={} dislikes={}",
                next.diet(), next.allergies(), next.medicalConstraints(), next.dislikes());
        return next;
    }
}
