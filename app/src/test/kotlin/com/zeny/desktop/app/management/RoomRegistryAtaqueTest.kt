package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomInput
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.RoomResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O ataque do testador à M7 E01: autorização, concorrência, `412`, validação local e `ROOM_OCCUPIED`. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class RoomRegistryAtaqueTest {
    private val manage = setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE)
    private val gate = CompletableDeferred<Unit>()

    private fun TestScope.rooms(
        source: RoomRegistrySource,
        permissions: Set<String> = manage,
    ) = RoomRegistryRoomsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.types(
        source: RoomRegistrySource,
        permissions: Set<String> = manage,
    ) = RoomTypesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.areas(source: RoomRegistrySource) =
        AreasState(source, backgroundScope, manage).also { runCurrent() }

    private fun TestScope.features(source: RoomRegistrySource) =
        RoomFeaturesState(source, backgroundScope, manage).also { runCurrent() }

    // ---------- Autorização ----------

    @Test
    fun managementOpensWithRegistryManageAndNotWithRegistryReadAlone() {
        assertTrue("rooms.registry.manage" in Area.MANAGEMENT.permissions)
        assertFalse("rooms.registry.read" in Area.MANAGEMENT.permissions)
    }

    @Test
    fun manageWithoutAnyReadShowsNoSectionAndReadsNothing() =
        runComposeUiTest {
            val rooms = FakeRoomRegistrySource()
            val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
            val connection =
                Proxy.newProxyInstance(
                    ServerConnection::class.java.classLoader,
                    arrayOf(ServerConnection::class.java),
                ) { _, method, _ ->
                    when (method.name) {
                        "getState" -> flow
                        "hotelSettingsSource" -> FakeHotelSettingsSource()
                        "roomRegistrySource" -> rooms
                        "close" -> Unit
                        else -> error("chamada inesperada: ${method.name}")
                    }
                } as ServerConnection
            setContent { ZenyTheme { ManagementArea(connection, "s-1", setOf(ROOMS_REGISTRY_MANAGE), {}) } }
            onNodeWithText(HotelSettingsText.NO_SECTION).assertExists()
            onNodeWithTag("management-section-ROOMS").assertDoesNotExist()
            assertEquals(0, rooms.roomReads + rooms.typeReads + rooms.areaReads + rooms.featureReads)
        }

    @Test
    fun forbiddenOnCreateKeepsTheFormOpenShowsAMessageAndAllowsRetry() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = rooms(source)
            state.startCreate()
            state.number = "301"
            state.roomTypeId = TYPE_1
            source.failWith = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            state.save()
            runCurrent()

            assertTrue(state.formOpen)
            assertFalse(state.saving)
            assertFalse(state.staleOffered)
            assertNotNull(state.message)
            assertTrue(state.canSave)
            source.failWith = null
            state.save()
            runCurrent()
            assertEquals(2, source.roomCreates.size)
            assertFalse(state.formOpen)
        }

    @Test
    fun forbiddenOnOpeningTheEditClosesTheFormWithAMessage() =
        runTest {
            val source = FakeRoomRegistrySource()
            val failing =
                object : RoomRegistrySource by source {
                    override suspend fun room(id: String): RegistryVersion<RoomResponse> =
                        throw ApiError.Problem(403, "FORBIDDEN", null, emptyList())
                }
            val state = rooms(failing)
            state.edit(source.rooms.first())
            runCurrent()

            assertFalse(state.formOpen)
            assertFalse(state.opening)
            assertNotNull(state.message)
            assertTrue(source.roomUpdates.isEmpty())
        }

    // ---------- Concorrência ----------

    @Test
    fun staleEtagIsNeverReusedAfterReloadForRooms() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = rooms(source)
            state.edit(source.rooms.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            source.failWith = null
            state.reload()
            runCurrent()
            state.edit(source.rooms.first())
            runCurrent()
            state.save()
            runCurrent()

            assertEquals(listOf("\"r1\"", "\"r2\""), source.roomUpdates.map { it.third })
        }

    @Test
    fun staleEtagIsNeverReusedAfterReloadForTypes() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = types(source)
            state.edit(source.types.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.save()
            runCurrent()
            source.failWith = null
            state.reload()
            runCurrent()
            state.edit(source.types.first())
            runCurrent()
            state.save()
            runCurrent()

            assertEquals(listOf("\"t1\"", "\"t2\""), source.typeUpdates.map { it.third })
        }

    @Test
    fun staleEtagIsNeverReusedAfterReloadForAreasAndFeatures() =
        runTest {
            val source = FakeRoomRegistrySource()
            val a = areas(source)
            a.edit(source.areas.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            a.save()
            runCurrent()
            source.failWith = null
            a.reload()
            runCurrent()
            a.edit(source.areas.first())
            runCurrent()
            a.save()
            runCurrent()
            assertEquals(listOf("\"a1\"", "\"a2\""), source.areaUpdates.map { it.third })

            val f = features(source)
            f.edit(source.features.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            f.save()
            runCurrent()
            source.failWith = null
            f.reload()
            runCurrent()
            f.edit(source.features.first())
            runCurrent()
            f.save()
            runCurrent()
            assertEquals(listOf("\"f1\"", "\"f2\""), source.featureUpdates.map { it.third })
        }

    @Test
    fun doubleClickOnSaveWhileEditingSendsOnePut() =
        runTest {
            val source = FakeRoomRegistrySource()
            val slow =
                object : RoomRegistrySource by source {
                    override suspend fun updateRoom(
                        id: String,
                        input: RoomInput,
                        etag: String,
                    ): RegistryVersion<RoomResponse> {
                        gate.await()
                        return source.updateRoom(id, input, etag)
                    }
                }
            val state = rooms(slow)
            state.edit(source.rooms.first())
            runCurrent()
            state.floor = "3º"
            state.save()
            state.save()
            runCurrent()
            state.save()
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, source.roomUpdates.size)
        }

    @Test
    fun doubleClickOnCreateSendsOneRequestForRoomsAndTypes() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.createGate = CompletableDeferred()
            val r = rooms(source)
            r.startCreate()
            r.number = "401"
            r.roomTypeId = TYPE_1
            r.save()
            r.save()
            runCurrent()
            val t = types(source)
            t.startCreate()
            t.code = "NEW"
            t.name = "Novo"
            t.save()
            t.save()
            runCurrent()
            source.createGate?.complete(Unit)
            runCurrent()

            assertEquals(1, source.roomCreates.size)
            assertEquals(1, source.typeCreates.size)
        }

    @Test
    fun deactivateInFlightIgnoresASecondConfirmationAndNewAsks() =
        runTest {
            val source = FakeRoomRegistrySource()
            val slow =
                object : RoomRegistrySource by source {
                    override suspend fun deactivateRoom(id: String): RoomResponse {
                        gate.await()
                        return source.deactivateRoom(id)
                    }
                }
            val state = rooms(slow)
            state.askToggle(source.rooms.first())
            state.confirmToggle()
            runCurrent()
            state.askToggle(source.rooms.first())
            assertNull(state.pendingToggle, "com um envio em voo não se pede outra confirmação")
            state.confirmToggle()
            gate.complete(Unit)
            runCurrent()

            assertEquals(listOf("deactivate:$ROOM_1"), source.toggles)
        }

    // ---------- ROOM_OCCUPIED ----------

    @Test
    fun deactivatingAnOccupiedRoomShowsTheServerDetailAndKeepsTheRoomActive() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = rooms(source)
            source.failWith =
                ApiError.Problem(422, "ROOM_OCCUPIED", "A UH está ocupada e não pode ser desativada.", emptyList())
            state.askToggle(source.rooms.first())
            state.confirmToggle()
            runCurrent()

            assertEquals("A UH está ocupada e não pode ser desativada.", state.message)
            assertTrue(state.visible.any { it.id.toString() == ROOM_1 && it.active })
            assertFalse(state.saving)
        }

    @Test
    fun deactivatingAnOccupiedRoomWithoutDetailNeverShowsTheRawCode() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = rooms(source)
            source.failWith = ApiError.Problem(422, "ROOM_OCCUPIED", null, emptyList())
            state.askToggle(source.rooms.first())
            state.confirmToggle()
            runCurrent()

            val shown = assertNotNull(state.message)
            assertFalse("ROOM_OCCUPIED" in shown, shown)
        }

    // ---------- Critérios: PUT, validação, duplicidade ----------

    @Test
    fun editingARoomWithInactiveTypeAndFeatureResendsBoth() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.types[1] = source.types[1].copy(active = false)
            source.features[1] = source.features[1].copy(active = false)
            source.rooms[1] = roomResponse(ROOM_2, "102", TYPE_2, listOf(FEATURE_2), floor = "2", notes = "n")
            val state = rooms(source)
            state.edit(source.rooms[1])
            runCurrent()
            state.notes = "outra"
            state.save()
            runCurrent()

            assertEquals(RoomInput("102", TYPE_2, listOf(FEATURE_2), "2", "outra"), source.roomUpdates.single().second)
        }

    @Test
    fun editingATypeKeepsAnInactiveFeatureAndTheDisplayOrder() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.features[0] = source.features[0].copy(active = false)
            source.types[1] = roomTypeResponse(TYPE_2, "LUX", "Luxo", displayOrder = 7, featureIds = listOf(FEATURE_1))
            val state = types(source)
            state.edit(source.types[1])
            runCurrent()
            state.save()
            runCurrent()

            val sent = source.typeUpdates.single().second
            assertEquals(listOf(FEATURE_1), sent.featureIds)
            assertEquals(7, sent.displayOrder)
        }

    @Test
    fun roomNumberPatternBoundariesAreEnforcedLocally() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = rooms(source)

            fun refused(number: String): Boolean {
                state.startCreate()
                state.number = number
                state.roomTypeId = TYPE_1
                state.save()
                return state.fieldErrors.containsKey("number")
            }
            assertFalse(refused("ABCDEFGHIJ"), "10 caracteres cabem")
            runCurrent()
            assertTrue(refused("ABCDEFGHIJK"), "11 caracteres não")
            assertTrue(refused("-1"))
            assertTrue(refused("1 2"))
            assertTrue(refused("1_2"))
            assertTrue(refused(""))
            assertTrue(refused("٣٤٥"), "dígitos não ASCII não passam")
            runCurrent()
            assertEquals(1, source.roomCreates.size, "só o número válido foi à rede")
        }

    @Test
    fun duplicateNumberInAnotherCaseMarksTheFieldAndKeepsTheForm() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = rooms(source)
            state.startCreate()
            state.number = "a1"
            state.roomTypeId = TYPE_1
            source.failWith = ApiError.Problem(409, "ROOM_NUMBER_ALREADY_IN_USE", null, emptyList())
            state.save()
            runCurrent()

            assertTrue(state.formOpen)
            val shown = assertNotNull(state.fieldErrors["number"])
            assertFalse("ROOM_NUMBER_ALREADY_IN_USE" in shown)
            source.failWith = null
            state.number = "a2"
            state.save()
            runCurrent()
            assertTrue(state.fieldErrors.isEmpty())
            assertFalse(state.formOpen)
        }

    @Test
    fun typeNumericFieldsRejectOutOfRangeSignedAndHugeValuesWithoutTheNetwork() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = types(source)
            val bad =
                listOf(
                    "displayOrder" to { state.displayOrder = "10000" },
                    "displayOrder" to { state.displayOrder = "-1" },
                    "displayOrder" to { state.displayOrder = "99999999999999999999" },
                    "standardAdults" to { state.standardAdults = "0" },
                    "maxAdults" to { state.maxAdults = "21" },
                    "maxChildren" to { state.maxChildren = "21" },
                    "standardChildren" to { state.standardChildren = "1e1" },
                )
            for ((field, set) in bad) {
                state.startCreate()
                state.code = "OK"
                state.name = "Ok"
                set()
                state.save()
                assertTrue(state.fieldErrors.containsKey(field), "$field deveria ser recusado")
                state.cancelForm()
            }
            runCurrent()
            assertTrue(source.typeCreates.isEmpty())
        }

    @Test
    fun registryCodeAndNameLimitsAreEnforcedForTypesAndFeatures() =
        runTest {
            val source = FakeRoomRegistrySource()
            val f = features(source)

            fun featureRefused(
                code: String,
                name: String,
            ): Boolean {
                f.startCreate()
                f.code = code
                f.name = name
                f.save()
                val refused = f.fieldErrors.isNotEmpty()
                f.cancelForm()
                return refused
            }
            assertFalse(featureRefused("A".repeat(20), "N".repeat(80)))
            runCurrent()
            assertTrue(featureRefused("A".repeat(21), "x"))
            assertTrue(featureRefused("_A", "x"))
            assertTrue(featureRefused("-A", "x"))
            assertTrue(featureRefused("A", "N".repeat(81)))
            assertTrue(featureRefused("A", "   "))
            runCurrent()
            assertEquals(1, source.featureCreates.size)
        }

    @Test
    fun areaNameAndDescriptionLimitsAreEnforced() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = areas(source)
            state.startCreate()
            state.name = "N".repeat(81)
            state.kind = "POOL"
            state.description = "D".repeat(501)
            state.save()
            assertEquals(setOf("name", "description"), state.fieldErrors.keys)
            state.name = "N".repeat(80)
            state.description = "D".repeat(500)
            state.save()
            runCurrent()
            assertEquals(1, source.areaCreates.size)
        }
}
