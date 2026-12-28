package com.cerium.campaigns.core.model;

/**
 * Immutable supply stockpile stored inside a PoI.
 */
public record SupplyStock(double foodPoints, int ironIngots, int ironBlocks) {

    public static final SupplyStock ZERO = new SupplyStock(0.0, 0, 0);

    public SupplyStock {
        if (!Double.isFinite(foodPoints) || foodPoints < 0.0) {
            throw new IllegalArgumentException("foodPoints must be finite and >= 0");
        }
        if (ironIngots < 0) {
            throw new IllegalArgumentException("ironIngots must be >= 0");
        }
        if (ironBlocks < 0) {
            throw new IllegalArgumentException("ironBlocks must be >= 0");
        }
    }

    public SupplyStock add(double addedFood, int addedIngots, int addedBlocks) {
        return new SupplyStock(
                Math.max(0.0, this.foodPoints + addedFood),
                Math.max(0, this.ironIngots + addedIngots),
                Math.max(0, this.ironBlocks + addedBlocks)
        );
    }

    public SupplyStock consumeFood(double amount) {
        if (amount <= 0.0) {
            return this;
        }
        return new SupplyStock(
                Math.max(0.0, this.foodPoints - amount),
                this.ironIngots,
                this.ironBlocks
        );
    }

    public SupplyStock consumeIron(int ingots, int blocks) {
        return new SupplyStock(
                this.foodPoints,
                Math.max(0, this.ironIngots - Math.max(0, ingots)),
                Math.max(0, this.ironBlocks - Math.max(0, blocks))
        );
    }

    public boolean isEmpty() {
        return foodPoints <= 0.0 && ironIngots == 0 && ironBlocks == 0;
    }
}
