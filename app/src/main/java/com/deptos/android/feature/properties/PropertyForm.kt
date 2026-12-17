package com.deptos.android.feature.properties

import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.PropertyDraft
import com.deptos.android.domain.model.PropertyKind
import kotlinx.serialization.Serializable

@Serializable
data class PropertyForm(
    val name: String = "",
    val kind: String = PropertyKind.APARTMENT.wire,
    val description: String = "",
    val surface: String = "",
    val phone: String = "",
    val digicode: String = "",
    val street1: String = "",
    val street2: String = "",
    val zipCode: String = "",
    val city: String = "",
    val state: String = "",
    val country: String = "",
    val price: String = "",
)

fun Property.toForm(): PropertyForm = PropertyForm(
    name = name,
    kind = type.wire,
    description = description.orEmpty(),
    surface = surface.orEmpty(),
    phone = phone.orEmpty(),
    digicode = digicode.orEmpty(),
    street1 = street1.orEmpty(),
    street2 = street2.orEmpty(),
    zipCode = zipCode.orEmpty(),
    city = city.orEmpty(),
    state = state.orEmpty(),
    country = country.orEmpty(),
    price = price.orEmpty(),
)

fun PropertyForm.toDraft(): PropertyDraft = PropertyDraft(
    name = name.trim(),
    type = PropertyKind.fromWire(kind) ?: PropertyKind.APARTMENT,
    description = description.trim(),
    surface = surface.trim(),
    phone = phone.trim(),
    digicode = digicode.trim(),
    street1 = street1.trim(),
    street2 = street2.trim(),
    zipCode = zipCode.trim(),
    city = city.trim(),
    state = state.trim(),
    country = country.trim(),
    price = price.trim(),
)

enum class PropertyFormField {
    NAME,
    SURFACE,
    PRICE,
}

fun PropertyForm.firstErrorField(
    nameError: Boolean,
    surfaceError: Boolean,
    priceError: Boolean,
): PropertyFormField? = when {
    nameError -> PropertyFormField.NAME
    surfaceError -> PropertyFormField.SURFACE
    priceError -> PropertyFormField.PRICE
    else -> null
}
