package org.narxoz.parcel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.narxoz.parcel.ParcelStatus.*;

class ParcelStatusPolicyTest {
    @Test
    void definesInitialStatusAndAllowedRoutes() {
        assertEquals(REGISTERED, ParcelStatusPolicy.initialStatus());
        assertTrue(ParcelStatusPolicy.allows(REGISTERED, AT_WAREHOUSE));
        assertTrue(ParcelStatusPolicy.allows(IN_TRANSIT, CUSTOMS));
        assertTrue(ParcelStatusPolicy.allows(CUSTOMS, AT_DESTINATION));
        assertTrue(ParcelStatusPolicy.allows(READY_FOR_PICKUP, DELIVERED));
        assertFalse(ParcelStatusPolicy.allows(IN_TRANSIT, CANCELLED));
        assertFalse(ParcelStatusPolicy.allows(REGISTERED, DELIVERED));
        assertFalse(ParcelStatusPolicy.allows(DELIVERED, REGISTERED));
        assertFalse(ParcelStatusPolicy.allows(CANCELLED, REGISTERED));
    }
}
