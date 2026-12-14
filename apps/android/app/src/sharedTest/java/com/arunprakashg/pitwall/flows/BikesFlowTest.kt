package com.arunprakashg.pitwall.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.protocol.Models
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A rider who paired before bikes were kept updates the app: their bike is made from the pairing and takes
 * their rides and fill-ups. Then they add a second bike, ride it, and forget it.
 */
@RunWith(AndroidJUnit4::class)
class BikesFlowTest {
    private val day = 86_400_000L
    private val t0 = 1_772_000_000_000L

    @get:Rule val app = FreshApp(seed = { ctx ->
        Settings(ctx).apply {
            bikeAddress = "AA:BB:CC:00:0A:1B"
            bikeName = "RTR310_0A1B"
            modelId = Models.RTR_310.id
        }
        runBlocking {
            val db = PitwallDb.get(ctx)
            db.rides().insert(Ride(origin = RideOrigin.BIKE, startMs = t0, endMs = t0 + 3_600_000, durationS = 3600, distanceKm = 40.0))
            db.rides().insert(Ride(origin = RideOrigin.IMPORT, startMs = t0 + day, endMs = t0 + day + 1_800_000, durationS = 1800, distanceKm = 12.0))
            db.rides().insert(Ride(origin = RideOrigin.DEMO, startMs = t0 + 2 * day, endMs = t0 + 2 * day + 600_000, durationS = 600, distanceKm = 3.0))
            db.garage().insert(FillUp(atMs = t0 + day / 2, odoKm = 12_000.0, litres = 6.0, pricePerLitre = 118.0))
        }
    })

    @Test fun pairedRiderGetsTheirBikeThenAddsAnother() = runBlocking {
        val ctx = app.context
        val db = PitwallDb.get(ctx)
        val s = Settings(ctx)

        Bikes.ensure(ctx)
        Bikes.ensure(ctx)   // the next start changes nothing
        val bikes = db.bikes().list()
        assertEquals(1, bikes.size)
        val first = bikes[0]
        assertEquals("My RTR 310", first.name)
        assertEquals("RTR310_0A1B", first.pairedAs)
        assertEquals(true, first.paired)
        assertEquals(first.id, s.bikeId)
        val rides = db.rides().allFinished()
        assertEquals(listOf(first.id, first.id), rides.filter { it.origin != RideOrigin.DEMO }.map { it.bikeId })
        assertNull(rides.single { it.origin == RideOrigin.DEMO }.bikeId)
        assertEquals(first.id, db.garage().fillUps().first().single().bikeId)

        // Pairing the same bike again finds it instead of making a second one.
        assertEquals(first.id, Bikes.adopt(ctx, "aa:bb:cc:00:0a:1b", "RTR310_0A1B").id)
        assertEquals(1, db.bikes().list().size)

        // A second bike: it becomes the active one, and the app talks to it as its model.
        val second = Bikes.add(ctx, "AA:BB:CC:00:0C:3D", "RR310_0C3D", "My RR 310", Models.RR_310.id)
        assertEquals(second.id, s.bikeId)
        assertEquals("AA:BB:CC:00:0C:3D", s.bikeAddress)
        assertEquals(Models.RR_310.id, s.modelId)
        assertEquals(second.id, Bikes.current(ctx))
        // The first bike's rides stay its own.
        assertEquals(2, db.rides().allFinished().count { it.bikeId == first.id })

        // Forgetting it keeps its row and goes back to the first bike.
        val next = Bikes.forgotten(ctx, db.bikes().get(second.id)!!)
        assertEquals(first.id, next?.id)
        assertEquals(first.id, s.bikeId)
        assertEquals("AA:BB:CC:00:0A:1B", s.bikeAddress)
        assertEquals(Models.RTR_310.id, s.modelId)
        assertEquals(false, db.bikes().get(second.id)!!.paired)

        // Adding it again, as a different model, brings back the same row.
        val again = Bikes.add(ctx, "AA:BB:CC:00:0C:3D", "RR310_0C3D", "My RTR 310 #2", Models.RTR_310.id)
        assertEquals(second.id, again.id)
        assertEquals(2, db.bikes().list().size)
        assertEquals(Models.RTR_310.id, db.bikes().get(second.id)!!.modelId)
    }
}
