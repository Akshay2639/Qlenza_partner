// Drop this file into the Qlenza customer app (com.da.qlenza), next to AppViewModel.kt.
// It connects the customer app to the Qlenza Partner app through the shared Firestore
// collection `bookings/`. See INTEGRATION.md for where to call it.
//
// Requires (customer app build.gradle):
//   implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
// Firestore and Auth are already in the customer app.

package com.da.qlenza

import com.google.android.gms.maps.model.LatLng
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await

/** What the partner app reports back for a booking. */
data class LiveAssignment(
    val status: String,          // searching | assigned | on_the_way | arrived | in_progress | completed | cancelled
    val partnerName: String?,
    val partnerPhone: String?,
    val partnerRating: Double?,
    val partnerPosition: LatLng?,
    val etaMin: Int?,
    val otp: String,
    val extraMinutes: Int,
) {
    val isAssigned get() = partnerName != null && status != "searching"

    /** Maps the live status onto the customer app's existing Phase enum. */
    val phase: Phase?
        get() = when (status) {
            "assigned", "on_the_way" -> Phase.Arriving
            "arrived", "in_progress" -> Phase.InProgress
            "completed" -> Phase.Completed
            "searching" -> Phase.Scheduled
            else -> null
        }

    val statusText: String
        get() = when (status) {
            "searching" -> "Finding a professional near you…"
            "assigned" -> "$partnerName accepted your booking"
            "on_the_way" -> "$partnerName is on the way" + (etaMin?.let { " • $it min" } ?: "")
            "arrived" -> "$partnerName has arrived. Share code $otp to start"
            "in_progress" -> "$partnerName is working on it"
            "completed" -> "Completed by $partnerName"
            "cancelled" -> "Booking cancelled"
            else -> status
        }
}

object PartnerDispatch {
    private val bookings get() = FirebaseFirestore.getInstance().collection("bookings")

    /**
     * Publishes a new booking so registered, online professionals get it as a live offer.
     * Returns the Firestore document id — store it on the Booking (e.g. a new `remoteId` field)
     * so you can watch it and cancel it later.
     */
    suspend fun publish(booking: Booking, customerName: String, customerPhone: String): String {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("Customer must be signed in")
        val otp = (1000..9999).random().toString()
        val a = booking.address
        val doc = bookings.add(
            mapOf(
                "customerUid" to uid,
                "customerName" to customerName,
                "customerPhone" to customerPhone,
                "localBookingId" to booking.id,
                "serviceId" to booking.service.id,
                "serviceName" to booking.service.name,
                "minutes" to booking.minutes,
                "price" to booking.price,
                "address" to mapOf(
                    "label" to a.label,
                    "address" to a.address,
                    "details" to a.details,
                    "lat" to a.lat,
                    "lng" to a.lng,
                ),
                "scheduledAt" to booking.scheduledAtMillis,   // null = as soon as possible
                "otp" to otp,
                "status" to "searching",
                "source" to "customer-app",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        return doc.id
    }

    /** Live updates for one booking: who accepted it, where they are, and the current step. */
    fun watch(remoteId: String, onUpdate: (LiveAssignment) -> Unit): ListenerRegistration =
        bookings.document(remoteId).addSnapshotListener { d, _ ->
            if (d == null || !d.exists()) return@addSnapshotListener
            val lat = d.getDouble("partnerLat")
            val lng = d.getDouble("partnerLng")
            onUpdate(
                LiveAssignment(
                    status = d.getString("status") ?: "searching",
                    partnerName = d.getString("partnerName"),
                    partnerPhone = d.getString("partnerPhone"),
                    partnerRating = d.getDouble("partnerRating"),
                    partnerPosition = if (lat != null && lng != null) LatLng(lat, lng) else null,
                    etaMin = d.getLong("etaMin")?.toInt(),
                    otp = d.getString("otp") ?: "",
                    extraMinutes = (d.getLong("extraMinutes") ?: 0L).toInt(),
                ),
            )
        }

    fun cancel(remoteId: String) {
        bookings.document(remoteId).update(
            mapOf("status" to "cancelled", "updatedAt" to FieldValue.serverTimestamp()),
        )
    }

    /** Registered professionals currently online (for a "pros near you" list). */
    fun watchOnlinePartners(onUpdate: (List<Pair<String, String>>) -> Unit): ListenerRegistration =
        FirebaseFirestore.getInstance().collection("partners").whereEqualTo("online", true)
            .addSnapshotListener { snap, _ ->
                onUpdate(snap?.documents?.map { it.id to (it.getString("name") ?: "Professional") } ?: emptyList())
            }
}
