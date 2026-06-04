package com.svenruppert.mcp.common;

import java.time.LocalDate;
import java.util.Optional;

public record PantryItem(
        String name,
        double quantity,
        String unit,
        Optional<LocalDate> bestBefore,
        String category
) {

    public PantryItem {
        if (bestBefore == null) bestBefore = Optional.empty();
    }

    public PantryItem withQuantity(double newQuantity) {
        return new PantryItem(name, newQuantity, unit, bestBefore, category);
    }
}
