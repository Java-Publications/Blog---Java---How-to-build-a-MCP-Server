package com.svenruppert.mcp.rest;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.PantryItem;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class PantryRepository implements HasLogger {

    private final ConcurrentHashMap<String, PantryItem> items = new ConcurrentHashMap<>();

    public List<PantryItem> list() {
        List<PantryItem> snapshot = new ArrayList<>(items.values());
        snapshot.sort(Comparator.comparing(PantryItem::name, String.CASE_INSENSITIVE_ORDER));
        return snapshot;
    }

    public Optional<PantryItem> find(String name) {
        return Optional.ofNullable(items.get(name));
    }

    public Optional<PantryItem> create(PantryItem item) {
        PantryItem prev = items.putIfAbsent(item.name(), item);
        if (prev != null) {
            logger().info("Refusing to create duplicate pantry item: {}", item.name());
            return Optional.empty();
        }
        logger().info("Created pantry item: {} ({} {})", item.name(), item.quantity(), item.unit());
        return Optional.of(item);
    }

    public Optional<PantryItem> replace(String name, PantryItem replacement) {
        if (!items.containsKey(name)) return Optional.empty();
        PantryItem normalised = name.equals(replacement.name())
                ? replacement
                : new PantryItem(name, replacement.quantity(), replacement.unit(),
                replacement.bestBefore(), replacement.category());
        items.put(name, normalised);
        logger().info("Replaced pantry item: {}", name);
        return Optional.of(normalised);
    }

    public boolean delete(String name) {
        PantryItem removed = items.remove(name);
        if (removed != null) {
            logger().info("Deleted pantry item: {}", name);
            return true;
        }
        return false;
    }

    public enum AdjustOutcome { OK, NOT_FOUND, INSUFFICIENT }

    public record AdjustResult(AdjustOutcome outcome, Optional<PantryItem> item) {}

    public AdjustResult adjustQuantity(String name, double delta) {
        var ref = new java.util.concurrent.atomic.AtomicReference<AdjustOutcome>(AdjustOutcome.NOT_FOUND);
        PantryItem result = items.computeIfPresent(name, (k, current) -> {
            double newQuantity = current.quantity() + delta;
            if (newQuantity < 0) {
                ref.set(AdjustOutcome.INSUFFICIENT);
                return current;
            }
            ref.set(AdjustOutcome.OK);
            return current.withQuantity(newQuantity);
        });
        AdjustOutcome outcome = ref.get();
        logger().info("Adjust quantity for {} by {} -> {}", name, delta, outcome);
        return new AdjustResult(outcome, Optional.ofNullable(result));
    }

    public List<PantryItem> findExpiringWithin(int days) {
        LocalDate threshold = LocalDate.now().plusDays(days);
        List<PantryItem> matches = new ArrayList<>();
        for (PantryItem item : items.values()) {
            item.bestBefore().ifPresent(date -> {
                if (!date.isAfter(threshold)) matches.add(item);
            });
        }
        matches.sort(Comparator.comparing(p -> p.bestBefore().orElse(LocalDate.MAX)));
        return matches;
    }

    public void put(PantryItem item) {
        items.put(item.name(), item);
    }
}
