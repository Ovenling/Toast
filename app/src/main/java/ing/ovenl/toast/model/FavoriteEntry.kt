package ing.ovenl.toast.model

import kotlinx.serialization.Serializable

/** A saved, complete sign snapshot independent of history retention and personal theme edits. */
@Serializable
data class FavoriteEntry(val id: String, val key: String, val sign: SignSnapshot, val createdAt: Long)
