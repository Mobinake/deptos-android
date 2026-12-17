package com.deptos.android.testing

import androidx.core.content.FileProvider

/**
 * `FileProvider` guarda su PathStrategy en un mapa estático por autoridad; Robolectric
 * cambia `filesDir` entre tests, así que hay que limpiar el mapa antes de pedir URIs.
 */
fun resetFileProviderCache() {
    val field = FileProvider::class.java.getDeclaredField("sCache")
    field.isAccessible = true
    (field.get(null) as? MutableMap<*, *>)?.clear()
}
