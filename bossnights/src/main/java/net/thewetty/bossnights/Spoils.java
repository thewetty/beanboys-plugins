package net.thewetty.bossnights;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

/**
 * Who gets the two big prizes of one boss. The last hit wins the tiny boss. The book goes to someone else by an even
 * draw, so that it isn't always the best armed player. Nobody gets both while there is anyone else to share with.
 */
record Spoils(UUID pet, UUID book) {
    /**
     * @param damage every fighter and the damage he did
     * @param here whether someone is online
     * @param hasPet whether someone already owns this tiny boss
     * @param enough the share of all damage that someone needs for the draw, 0 to 1
     */
    static Spoils split(Map<UUID, Double> damage, UUID last, Predicate<UUID> here, Predicate<UUID> hasPet, double enough, RandomGenerator random) {
        double all = damage.values().stream().mapToDouble(Double::doubleValue).sum();
        List<UUID> worthy = new ArrayList<>(damage.keySet().stream().filter(id -> here.test(id) && damage.get(id) >= all * enough).toList());
        if (worthy.isEmpty()) {
            worthy.addAll(damage.keySet().stream().filter(here).toList());
        }
        UUID pet = last;
        if (hasPet.test(last)) {
            // He has that one already, so somebody without it gets a chance.
            pet = draw(worthy.stream().filter(id -> !hasPet.test(id)).toList(), random);
        }
        UUID winner = pet;
        List<UUID> others = worthy.stream().filter(id -> !id.equals(winner)).toList();
        UUID book = draw(others.isEmpty() ? worthy : others, random);
        // Everyone has left: it lies where the boss fell.
        return new Spoils(pet, book == null ? last : book);
    }

    private static UUID draw(List<UUID> from, RandomGenerator random) {
        return from.isEmpty() ? null : from.get(random.nextInt(from.size()));
    }
}
