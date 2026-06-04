package com.svenruppert.mcp.common;

import java.util.List;

public record DietaryProfile(
        String diet,
        List<String> allergies,
        List<String> medicalConstraints,
        List<String> dislikes
) {

    public DietaryProfile {
        allergies = allergies == null ? List.of() : List.copyOf(allergies);
        medicalConstraints = medicalConstraints == null ? List.of() : List.copyOf(medicalConstraints);
        dislikes = dislikes == null ? List.of() : List.copyOf(dislikes);
    }
}
