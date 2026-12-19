package com.deptos.android.domain.model

enum class SyncStatus(val wire: String) {
    SYNCED("SYNCED"),
    PENDING_CREATE("PENDING_CREATE"),
    PENDING_UPDATE("PENDING_UPDATE"),
    FAILED_CONFLICT("FAILED_CONFLICT"),
    ;

    companion object {
        fun fromWire(value: String?): SyncStatus =
            entries.firstOrNull { it.wire == value } ?: SYNCED
    }
}

enum class SyncOperation(val wire: String) {
    CREATE("CREATE"),
    UPDATE("UPDATE"),
    DELETE("DELETE"),
    ;

    companion object {
        fun fromWire(value: String?): SyncOperation? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class SyncEntityType(val wire: String) {
    PROPERTY("PROPERTY"),
    LEASE("LEASE"),
    TENANT("TENANT"),
    RENT("RENT"),
    ;

    companion object {
        fun fromWire(value: String?): SyncEntityType? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class PropertyKind(val wire: String) {
    APARTMENT("apartment"),
    BUILDING("building"),
    ROOM("room"),
    OFFICE("office"),
    STORE("store"),
    GARAGE("garage"),
    PARKING("parking"),
    LETTERBOX("letterbox"),
    ;

    companion object {
        fun fromWire(value: String?): PropertyKind? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class LeaseTimeRange(val wire: String) {
    HOURS("hours"),
    DAYS("days"),
    WEEKS("weeks"),
    MONTHS("months"),
    YEARS("years"),
    ;

    companion object {
        fun fromWire(value: String?): LeaseTimeRange? =
            entries.firstOrNull { it.wire == value }
    }
}

data class Property(
    val localId: String,
    val serverId: Int? = null,
    val name: String,
    val type: PropertyKind,
    val description: String? = null,
    val surface: String? = null,
    val phone: String? = null,
    val digicode: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val price: String? = null,
    val status: String = STATUS_VACANT,
    val parentId: Int? = null,
    val floor: String? = null,
    val syncStatus: SyncStatus = SyncStatus.SYNCED,
    val createdAt: String = "",
    val updatedAt: String = "",
    val duplicateWarning: DuplicateWarning? = null,
) {
    companion object {
        const val STATUS_VACANT = "vacant"
        const val STATUS_OCCUPIED = "occupied"
    }
}

data class PropertyDraft(
    val name: String,
    val type: PropertyKind,
    val description: String? = null,
    val surface: String? = null,
    val phone: String? = null,
    val digicode: String? = null,
    val street1: String? = null,
    val street2: String? = null,
    val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val price: String? = null,
    val parentId: Int? = null,
    val floor: String? = null,
)

data class Lease(
    val localId: String,
    val serverId: Int? = null,
    val name: String,
    val description: String? = null,
    val numberOfTerms: Int = 1,
    val timeRange: LeaseTimeRange = LeaseTimeRange.MONTHS,
    val active: Boolean = true,
    val autoRenew: Boolean = false,
    val syncStatus: SyncStatus = SyncStatus.SYNCED,
    val createdAt: String = "",
    val updatedAt: String = "",
    val duplicateWarning: DuplicateWarning? = null,
)

data class LeaseDraft(
    val name: String,
    val description: String? = null,
    val numberOfTerms: Int,
    val timeRange: LeaseTimeRange,
    val active: Boolean = true,
    val autoRenew: Boolean = false,
)
