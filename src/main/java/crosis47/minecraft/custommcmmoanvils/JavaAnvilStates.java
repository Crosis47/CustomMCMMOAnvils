package crosis47.minecraft.custommcmmoanvils;

/** Numeric block states from the running Java registry, in north/east/south/west order. */
final class JavaAnvilStates {
    private final int[] undamaged;
    private final int[] chipped;
    private final int[] damaged;

    JavaAnvilStates(int[] undamaged, int[] chipped, int[] damaged) {
        this.undamaged = undamaged;
        this.chipped = chipped;
        this.damaged = damaged;
    }

    int ordinary(int state) {
        if (state == chipped[2]) return chipped[0];
        if (state == chipped[3]) return chipped[1];
        if (state == damaged[2]) return damaged[0];
        if (state == damaged[3]) return damaged[1];
        return state;
    }

    int render(int state, AnvilType station) {
        if (station == null) return ordinary(state);
        var custom = station == AnvilType.REPAIR ? chipped : damaged;
        if (state == undamaged[0] || state == undamaged[2]) return custom[2];
        if (state == undamaged[1] || state == undamaged[3]) return custom[3];
        return ordinary(state);
    }

    boolean isUndamaged(int state) {
        for (int candidate : undamaged) {
            if (state == candidate) return true;
        }
        return false;
    }

    boolean mayChange(int state, boolean hasStations) {
        return state != ordinary(state) || hasStations && isUndamaged(state);
    }
}
