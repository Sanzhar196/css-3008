package org.narxoz.parcel;

import java.util.Map;
import java.util.Set;
import java.util.Arrays;
import java.util.List;

import static org.narxoz.parcel.ParcelStatus.*;

public final class ParcelStatusPolicy {
    private static final Map<ParcelStatus, Set<ParcelStatus>> TRANSITIONS = Map.of(
            REGISTERED, Set.of(AT_WAREHOUSE, CANCELLED),
            AT_WAREHOUSE, Set.of(IN_TRANSIT, CANCELLED),
            IN_TRANSIT, Set.of(CUSTOMS, AT_DESTINATION),
            CUSTOMS, Set.of(IN_TRANSIT, AT_DESTINATION),
            AT_DESTINATION, Set.of(READY_FOR_PICKUP),
            READY_FOR_PICKUP, Set.of(DELIVERED),
            DELIVERED, Set.of(),
            CANCELLED, Set.of());

    private ParcelStatusPolicy() {}

    public static ParcelStatus initialStatus() {
        return REGISTERED;
    }

    public static boolean allows(ParcelStatus from, ParcelStatus to) {
        return TRANSITIONS.get(from).contains(to);
    }

    static boolean isClosed(ParcelStatus status) {
        return TRANSITIONS.get(status).isEmpty();
    }

    static List<ParcelStatus> allowedAfter(ParcelStatus from) {
        return Arrays.stream(ParcelStatus.values()).filter(to -> allows(from, to)).toList();
    }
}
