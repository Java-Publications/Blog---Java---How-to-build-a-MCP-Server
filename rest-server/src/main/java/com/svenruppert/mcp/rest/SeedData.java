package com.svenruppert.mcp.rest;

import com.svenruppert.mcp.common.DietaryProfile;
import com.svenruppert.mcp.common.PantryItem;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public final class SeedData {

    private SeedData() {
    }

    public static void seed(PantryRepository pantry, ProfileRepository profile) {
        LocalDate today = LocalDate.now();
        pantry.put(item("Flour",      500,  "g",     "Pantry",       today.plusDays(180)));
        pantry.put(item("Eggs",       10,   "piece", "Refrigerator", today.plusDays(21)));
        pantry.put(item("Tomatoes",   600,  "g",     "Refrigerator", today.plusDays(5)));
        pantry.put(item("Mozzarella", 250,  "g",     "Refrigerator", today.plusDays(10)));
        pantry.put(item("Basil",      1,    "bunch", "Refrigerator", today.plusDays(3)));
        pantry.put(item("Olive oil",  750,  "ml",    "Pantry",       today.plusDays(365)));
        pantry.put(item("Spaghetti",  500,  "g",     "Pantry",       today.plusDays(500)));
        pantry.put(item("Garlic",     5,    "piece", "Pantry",       today.plusDays(30)));
        pantry.put(item("Onions",     1000, "g",     "Pantry",       today.plusDays(60)));
        pantry.put(item("Rice",       1000, "g",     "Pantry",       today.plusDays(500)));
        pantry.put(item("Lentils",    500,  "g",     "Pantry",       today.plusDays(500)));
        pantry.put(item("Yogurt",     500,  "g",     "Refrigerator", today.plusDays(14)));
        pantry.put(item("Carrots",    800,  "g",     "Refrigerator", today.plusDays(20)));
        pantry.put(item("Lemons",     4,    "piece", "Refrigerator", today.plusDays(14)));
        pantry.put(item("Parmesan",   200,  "g",     "Refrigerator", today.plusDays(60)));

        profile.replace(new DietaryProfile(
                "vegetarian",
                List.of(),
                List.of("low-sodium"),
                List.of("nuts")
        ));
    }

    private static PantryItem item(String name, double qty, String unit, String category, LocalDate bestBefore) {
        return new PantryItem(name, qty, unit, Optional.of(bestBefore), category);
    }
}
