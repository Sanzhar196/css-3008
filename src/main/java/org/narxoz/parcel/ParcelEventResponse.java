package org.narxoz.parcel;

import java.time.Instant;
import java.util.UUID;

public record ParcelEventResponse(long id, ParcelStatus fromStatus, ParcelStatus toStatus,
                                  Instant occurredAt, UUID facilityId, String facilityLocation,
                                  String actorUsername) {}
