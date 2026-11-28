package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.AreaResponse
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A escolha de seção da "Gestão" e a seção "UHs" (abas "Áreas" e "Características"). */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaTest {
    private val hotelRead = "hotel.settings.read"

    private fun connection(
        hotel: HotelSettingsSource? = FakeHotelSettingsSource(),
        rooms: RoomRegistrySource? = FakeRoomRegistrySource(),
        rates: RateRegistrySource? = FakeRateRegistrySource(),
        access: AccessSource? = FakeAccessSource(),
        finance: FinanceRegistrySource? = FakeFinanceRegistrySource(),
    ): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow
                "hotelSettingsSource" -> hotel
                "roomRegistrySource" -> rooms
                "rateRegistrySource" -> rates
                "rateCatalogSource" -> rates as? RateCatalogSource
                "ratePricingSource" -> FakeRatePricingSource()
                "accessSource" -> access
                "financeRegistrySource" -> finance
                "close" -> Unit
                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun withOnlyRoomsReadOnlyTheRoomsSectionAppears() =
        runComposeUiTest {
            val hotel = FakeHotelSettingsSource()
            setContent { ZenyTheme { ManagementArea(connection(hotel), "s-1", setOf(ROOMS_REGISTRY_READ), {}) } }
            onNodeWithTag("management-section-ROOMS").assertExists()
            onNodeWithTag("management-section-HOTEL").assertDoesNotExist()
            onNodeWithTag("rooms-tab-FEATURES").assertExists()
            onNodeWithTag("management-tab-DATA").assertDoesNotExist()
            assertEquals(0, hotel.reads)
        }

    @Test
    fun withOnlyHotelSettingsReadOnlyTheHotelSectionAppears() =
        runComposeUiTest {
            val rooms = FakeRoomRegistrySource()
            setContent { ZenyTheme { ManagementArea(connection(rooms = rooms), "s-1", setOf(hotelRead), {}) } }
            onNodeWithTag("management-section-HOTEL").assertExists()
            onNodeWithTag("management-section-ROOMS").assertDoesNotExist()
            onNodeWithTag("management-tab-DATA").assertExists()
            onNodeWithTag("rooms-tab-FEATURES").assertDoesNotExist()
            assertEquals(0, rooms.featureReads + rooms.areaReads)
        }

    @Test
    fun withBothReadsTheChoiceOffersBothSections() =
        runComposeUiTest {
            setContent {
                ZenyTheme { ManagementArea(connection(), "s-1", setOf(hotelRead, ROOMS_REGISTRY_READ), {}) }
            }
            onNodeWithTag("management-section-HOTEL").assertExists()
            onNodeWithTag("management-section-ROOMS").assertExists()
            onNodeWithTag("management-tab-DATA").assertExists()
            onNodeWithTag("management-section-ROOMS").performClick()
            waitForIdle()
            onNodeWithTag("rooms-tab-FEATURES").assertExists()
            onNodeWithTag("management-tab-DATA").assertDoesNotExist()
        }

    @Test
    fun withoutAnyReadTheNoSectionNoticeAppears() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf("iam.users.manage"), {}) } }
            onNodeWithText(HotelSettingsText.NO_SECTION).assertExists()
            onNodeWithTag("management-section-ROOMS").assertDoesNotExist()
            onNodeWithTag("management-section-HOTEL").assertDoesNotExist()
        }

    @Test
    fun roomsTabsAreReadOnlyWithoutManagePermission() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(ROOMS_REGISTRY_READ), {}) } }
            onNodeWithTag("rooms-tab-FEATURES").performClick()
            waitForIdle()
            onNodeWithTag("features-read-only").assertExists()
            onNodeWithTag("features-create").assertDoesNotExist()
            onNodeWithTag("features-edit-$FEATURE_1").assertDoesNotExist()
            onNodeWithTag("features-toggle-$FEATURE_1").assertDoesNotExist()
            onNodeWithTag("rooms-tab-AREAS").performClick()
            waitForIdle()
            onNodeWithTag("areas-read-only").assertExists()
            onNodeWithTag("areas-create").assertDoesNotExist()
            onNodeWithTag("areas-edit-$AREA_1").assertDoesNotExist()
            onNodeWithTag("areas-toggle-$AREA_1").assertDoesNotExist()
        }

    @Test
    fun creatingAFeatureFromTheTabSendsItOnce() =
        runComposeUiTest {
            val rooms = FakeRoomRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(rooms = rooms),
                        "s-1",
                        setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE),
                        {},
                    )
                }
            }
            onNodeWithTag("rooms-tab-FEATURES").performClick()
            waitForIdle()
            onNodeWithTag("features-create").performClick()
            onNodeWithTag("features-code").performTextInput("WIFI")
            onNodeWithTag("features-name").performTextInput("Wi-Fi")
            onNodeWithTag("features-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, rooms.featureCreates.size)
            onNodeWithTag("features-row-$FEATURE_3").assertExists()
        }

    @Test
    fun theAreasTabListsTheKindInPortugueseAndTheInactiveOnDemand() =
        runComposeUiTest {
            val rooms = FakeRoomRegistrySource()
            rooms.areas +=
                areaResponse(AREA_3, "Salão antigo", AreaResponse.Kind.HALL, active = false)
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(rooms = rooms),
                        "s-1",
                        setOf(ROOMS_REGISTRY_READ),
                        {},
                    )
                }
            }
            onNodeWithTag("rooms-tab-AREAS").performClick()
            waitForIdle()
            onNodeWithTag("areas-row-$AREA_1").assertExists()
            onNodeWithTag("areas-row-$AREA_3").assertDoesNotExist()
            onNodeWithTag("areas-show-inactive").performClick()
            waitForIdle()
            onNodeWithTag("areas-row-$AREA_3").assertExists()
            onNodeWithTag("areas-inactive-$AREA_3").assertExists()
            onNodeWithText("Salão").assertExists()
        }

    @Test
    fun aTypeCreatedInTheTypesTabIsOfferedByTheRoomsTab() =
        runComposeUiTest {
            val rooms = FakeRoomRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(rooms = rooms),
                        "s-1",
                        setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE),
                        {},
                    )
                }
            }
            onNodeWithTag("rooms-tab-TYPES").performClick()
            waitForIdle()
            onNodeWithTag("types-create").performClick()
            onNodeWithTag("types-code").performTextInput("SUITE")
            onNodeWithTag("types-name").performTextInput("Suíte")
            onNodeWithTag("types-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, rooms.typeCreates.size)

            onNodeWithTag("rooms-tab-ROOMS").performClick()
            waitForIdle()
            onNodeWithTag("rooms-create").performClick()
            onNodeWithTag("rooms-number").performTextInput("301")
            onNodeWithTag("rooms-type-$TYPE_3").performScrollTo().performClick()
            onNodeWithTag("rooms-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, rooms.roomCreates.size)
            assertEquals(TYPE_3, rooms.roomCreates.single().roomTypeId)
        }

    @Test
    fun aFeatureCreatedInTheFeaturesTabIsOfferedByTheTypeForm() =
        runComposeUiTest {
            val rooms = FakeRoomRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(rooms = rooms),
                        "s-1",
                        setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE),
                        {},
                    )
                }
            }
            onNodeWithTag("rooms-tab-FEATURES").performClick()
            waitForIdle()
            onNodeWithTag("features-create").performClick()
            onNodeWithTag("features-code").performTextInput("SPA")
            onNodeWithTag("features-name").performTextInput("Spa")
            onNodeWithTag("features-save").performScrollTo().performClick()
            waitForIdle()

            onNodeWithTag("rooms-tab-TYPES").performClick()
            waitForIdle()
            onNodeWithTag("types-create").performClick()
            onNodeWithTag("types-feature-$FEATURE_3").assertExists()
        }

    @Test
    fun theRatesSectionAppearsWithRatesPlansReadAndNotWithout() =
        runComposeUiTest {
            val rates = FakeRateRegistrySource()
            setContent { ZenyTheme { ManagementArea(connection(rates = rates), "s-1", setOf(RATES_PLANS_READ), {}) } }
            onNodeWithTag("management-section-RATES").assertExists()
            onNodeWithTag("rates-tab-SEASONS").assertExists()
            onNodeWithTag("rates-tab-PLANS").assertExists()
            onNodeWithTag("rates-tab-PRICES").assertExists()
            onNodeWithTag("management-section-ROOMS").assertDoesNotExist()
            waitForIdle()
            onNodeWithTag("seasons-row-$SEASON_1").assertExists()
        }

    @Test
    fun thePricesTabShowsThePlanGridAndTheBulkActionOnlyWithPricesManage() =
        runComposeUiTest {
            val rates = FakeRateRegistrySource()
            val permissions = setOf(RATES_PLANS_READ)
            setContent { ZenyTheme { ManagementArea(connection(rates = rates), "s-1", permissions, {}) } }
            onNodeWithTag("rates-tab-PRICES").performClick()
            waitForIdle()
            onNodeWithTag("prices-grid").assertExists()
            onNodeWithTag("prices-read-only").assertExists()
            onNodeWithTag("prices-bulk-open").assertDoesNotExist()
        }

    @Test
    fun withoutRatesPlansReadTheRatesSectionDoesNotAppearNorReads() =
        runComposeUiTest {
            val rates = FakeRateRegistrySource()
            setContent {
                ZenyTheme { ManagementArea(connection(rates = rates), "s-1", setOf(ROOMS_REGISTRY_READ), {}) }
            }
            onNodeWithTag("management-section-RATES").assertDoesNotExist()
            assertEquals(0, rates.seasonReads)
        }

    @Test
    fun seasonsAreReadOnlyWithoutRatesPricesManage() =
        runComposeUiTest {
            setContent {
                ZenyTheme { ManagementArea(connection(), "s-1", setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("seasons-read-only").assertExists()
            onNodeWithTag("seasons-create").assertDoesNotExist()
            onNodeWithTag("seasons-edit-$SEASON_1").assertDoesNotExist()
            onNodeWithTag("seasons-toggle-$SEASON_1").assertDoesNotExist()
        }

    @Test
    fun creatingASeasonFromTheTabSendsItOnce() =
        runComposeUiTest {
            val rates = FakeRateRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(rates = rates),
                        "s-1",
                        setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE),
                        {},
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("seasons-create").performClick()
            onNodeWithTag("seasons-name").performTextInput("Réveillon")
            onNodeWithTag("seasons-startsOn").performTextInput("29/12/2026")
            onNodeWithTag("seasons-endsOn").performTextInput("02/01/2027")
            onNodeWithTag("seasons-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, rates.seasonCreates.size)
            onNodeWithTag("seasons-row-$SEASON_3").assertExists()
        }

    @Test
    fun policyTabsAreReadOnlyWithoutRatesPlansManage() =
        runComposeUiTest {
            setContent {
                ZenyTheme { ManagementArea(connection(), "s-1", setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("rates-tab-CANCELLATION").performClick()
            waitForIdle()
            onNodeWithTag("cancellation-row-$CANCEL_1").assertExists()
            onNodeWithTag("cancellation-read-only").assertExists()
            onNodeWithTag("cancellation-create").assertDoesNotExist()
            onNodeWithTag("cancellation-toggle-$CANCEL_1").assertDoesNotExist()
            onNodeWithTag("rates-tab-GUARANTEE").performClick()
            waitForIdle()
            onNodeWithTag("guarantee-row-$GUARANTEE_1").assertExists()
            onNodeWithTag("guarantee-read-only").assertExists()
            onNodeWithTag("guarantee-create").assertDoesNotExist()
            onNodeWithTag("guarantee-toggle-$GUARANTEE_1").assertDoesNotExist()
        }

    @Test
    fun creatingACancellationPolicyFromTheTabSendsItOnce() =
        runComposeUiTest {
            val rates = FakeRateRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(connection(rates = rates), "s-1", setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE), {})
                }
            }
            waitForIdle()
            onNodeWithTag("rates-tab-CANCELLATION").performClick()
            waitForIdle()
            onNodeWithTag("cancellation-create").performClick()
            onNodeWithTag("cancellation-name").performTextInput("Rígida")
            onNodeWithTag("cancellation-deadlineHours").performTextInput("72")
            onNodeWithTag("cancellation-penalty-NIGHTS").performClick()
            onNodeWithTag("cancellation-penaltyNights").performTextInput("2")
            onNodeWithTag("cancellation-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, rates.cancellationCreates.size)
            onNodeWithTag("cancellation-row-$CANCEL_NEW").assertExists()
        }

    @Test
    fun plansAreReadOnlyWithoutRatesPlansManage() =
        runComposeUiTest {
            setContent {
                ZenyTheme { ManagementArea(connection(), "s-1", setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("rates-tab-PLANS").performClick()
            waitForIdle()
            onNodeWithTag("plans-row-$PLAN_1").assertExists()
            onNodeWithTag("plans-read-only").assertExists()
            onNodeWithTag("plans-create").assertDoesNotExist()
            onNodeWithTag("plans-toggle-$PLAN_1").assertDoesNotExist()
        }

    @Test
    fun switchingTabsKeepsThePlanEditionOpen() =
        runComposeUiTest {
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(),
                        "s-1",
                        setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, ROOMS_REGISTRY_READ),
                        {},
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("management-section-RATES").performClick()
            waitForIdle()
            onNodeWithTag("rates-tab-PLANS").performClick()
            waitForIdle()
            onNodeWithTag("plans-edit-$PLAN_1").performClick()
            waitForIdle()
            onNodeWithTag("plans-name").assertExists()
            onNodeWithTag("rates-tab-SEASONS").performClick()
            waitForIdle()
            onNodeWithTag("rates-tab-PLANS").performClick()
            waitForIdle()
            onNodeWithTag("plans-name").assertExists()
        }

    @Test
    fun creatingAPlanFromTheTabSendsItOnce() =
        runComposeUiTest {
            val rates = FakeRateRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(rates = rates),
                        "s-1",
                        setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, ROOMS_REGISTRY_READ),
                        {},
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("management-section-RATES").performClick()
            waitForIdle()
            onNodeWithTag("rates-tab-PLANS").performClick()
            waitForIdle()
            onNodeWithTag("plans-create").performClick()
            onNodeWithTag("plans-code").performTextInput("NOVO")
            onNodeWithTag("plans-name").performTextInput("Plano novo")
            onNodeWithTag("plans-channel-DIRECT").performScrollTo().performClick()
            onNodeWithTag("plans-roomType-$TYPE_A").performScrollTo().performClick()
            onNodeWithTag("plans-cancellation-$CANCEL_1").performScrollTo().performClick()
            onNodeWithTag("plans-guarantee-$GUARANTEE_1").performScrollTo().performClick()
            onNodeWithTag("plans-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, rates.planCreates.size)
            onNodeWithTag("plans-row-$PLAN_3").assertExists()
        }

    @Test
    fun theRolesSectionAppearsWithRolesReadAndIsReadOnlyWithoutManage() =
        runComposeUiTest {
            val access = FakeAccessSource()
            setContent { ZenyTheme { ManagementArea(connection(access = access), "s-1", setOf(IAM_ROLES_READ), {}) } }
            onNodeWithTag("management-section-ROLES").assertExists()
            waitForIdle()
            onNodeWithTag("roles-row-$ROLE_MANAGER").assertExists()
            onNodeWithTag("roles-row-$ROLE_OLD").assertDoesNotExist()
            onNodeWithTag("roles-read-only").assertExists()
            onNodeWithTag("roles-create").assertDoesNotExist()
            onNodeWithTag("roles-toggle-$ROLE_MANAGER").assertDoesNotExist()
            onNodeWithTag("roles-duplicate-$ROLE_MANAGER").assertDoesNotExist()
            onNodeWithTag("roles-system-$ROLE_ADMIN").assertExists()
            onNodeWithText("Modelo: Gerente").assertExists()
        }

    @Test
    fun withoutRolesReadTheRolesSectionDoesNotAppearNorReads() =
        runComposeUiTest {
            val access = FakeAccessSource()
            setContent {
                ZenyTheme { ManagementArea(connection(access = access), "s-1", setOf(ROOMS_REGISTRY_READ), {}) }
            }
            onNodeWithTag("management-section-ROLES").assertDoesNotExist()
            waitForIdle()
            assertEquals(0, access.listReads)
        }

    @Test
    fun theUsersSectionAppearsWithUsersReadEvenWithoutRolesRead() =
        runComposeUiTest {
            val access = FakeAccessSource()
            setContent { ZenyTheme { ManagementArea(connection(access = access), "s-1", setOf(P_USERS_READ), {}) } }
            onNodeWithTag("management-section-USERS").assertExists()
            onNodeWithTag("management-section-ROLES").assertDoesNotExist()
            waitForIdle()
            onNodeWithTag("users-row-$USER_BIA").assertExists()
            onNodeWithTag("users-row-$USER_OLD").assertDoesNotExist()
            onNodeWithTag("users-read-only").assertExists()
            onNodeWithTag("users-create").assertDoesNotExist()
            onNodeWithTag("users-toggle-$USER_BIA").assertDoesNotExist()
            onNodeWithTag("users-reset-password-$USER_BIA").assertDoesNotExist()
            onNodeWithTag("users-sessions-$USER_BIA").assertDoesNotExist()
            assertEquals(0, access.listReads)
            onNodeWithText("administrador").assertExists()
        }

    @Test
    fun theUsersSectionOffersCreateAndSessionsWithTheManagePermissions() =
        runComposeUiTest {
            val access = FakeAccessSource()
            setContent { ZenyTheme { ManagementArea(connection(access = access), "s-1", MANAGER_SESSION, {}) } }
            onNodeWithTag("management-section-USERS").performClick()
            waitForIdle()
            onNodeWithTag("users-create").performClick()
            waitForIdle()
            onNodeWithTag("user-form-dialog").assertExists()
            onNodeWithTag("user-form-login").performTextInput("carla.dias")
            onNodeWithTag("user-form-name").performTextInput("Carla Dias")
            onNodeWithTag("user-form-password").performTextInput("Provisoria#2026")
            onNodeWithTag("user-form-password-confirm").performTextInput("Provisoria#2026")
            onNodeWithTag("user-form-create").performClick()
            waitForIdle()
            assertEquals(
                "carla.dias",
                access.userCalls
                    .single()
                    .create
                    ?.login,
            )
            onNodeWithTag("users-row-$USER_NEW").assertExists()
            onNodeWithTag("users-sessions-$USER_BIA").performClick()
            waitForIdle()
            onNodeWithTag("user-sessions-current-$SESSION_HERE").assertExists()
            onNodeWithTag("user-sessions-revoke-$SESSION_HERE").assertDoesNotExist()
            onNodeWithTag("user-sessions-revoke-$SESSION_OTHER").assertExists()
        }

    @Test
    fun editingARoleShowsTheGrantsByModuleAndSendsTheWholeSet() =
        runComposeUiTest {
            val access = FakeAccessSource()
            setContent { ZenyTheme { ManagementArea(connection(access = access), "s-1", MANAGER_SESSION, {}) } }
            waitForIdle()
            onNodeWithTag("roles-edit-$ROLE_MANAGER").performClick()
            waitForIdle()
            onNodeWithTag("role-editor-dialog").assertExists()
            onNodeWithText("Faturamento").assertExists()
            onNodeWithTag("role-editor-not-own-$P_POSTINGS_REVERSE").performScrollTo().assertExists()
            onNodeWithTag("role-editor-save").performClick()
            waitForIdle()
            assertEquals(
                3,
                access.calls
                    .single()
                    .input
                    ?.grants
                    ?.size,
            )
        }

    @Test
    fun withCodesReadTheFinanceSectionOffersOnlyTheCodesTab() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(BILLING_CODES_READ), {}) } }
            onNodeWithTag("management-section-FINANCE").assertExists()
            onNodeWithTag("finance-tab-CODES").assertExists()
            onNodeWithTag("finance-tab-CASH_POINTS").assertDoesNotExist()
        }

    @Test
    fun withCashPointsManageTheFinanceSectionOffersOnlyTheCashPointsTab() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(BILLING_CASHPOINTS_MANAGE), {}) } }
            onNodeWithTag("management-section-FINANCE").assertExists()
            onNodeWithTag("finance-tab-CASH_POINTS").assertExists()
            onNodeWithTag("finance-tab-CODES").assertDoesNotExist()
        }

    @Test
    fun shiftsReadAddsTheCashPointsTabToCodesRead() =
        runComposeUiTest {
            val finance = FakeFinanceRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(finance = finance),
                        "s-1",
                        setOf(BILLING_CODES_READ, BILLING_SHIFTS_READ),
                        {},
                    )
                }
            }
            onNodeWithTag("finance-tab-CASH_POINTS").assertExists()
            onNodeWithTag("finance-tab-CODES").assertExists()
        }

    @Test
    fun codesManageWithoutAnyFinanceReadOffersNoSectionAndAsksForNothing() =
        runComposeUiTest {
            val finance = FakeFinanceRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(finance = finance),
                        "s-1",
                        setOf(BILLING_SHIFTS_READ, BILLING_CODES_MANAGE),
                        {},
                    )
                }
            }
            onNodeWithTag("management-section-FINANCE").assertDoesNotExist()
            onNodeWithText(HotelSettingsText.NO_SECTION).assertExists()
            assertEquals(0, finance.cashPointReads + finance.codeReads)
        }

    @Test
    fun financeTabsAreReadOnlyWithoutTheManagePermission() =
        runComposeUiTest {
            setContent {
                ZenyTheme {
                    ManagementArea(connection(), "s-1", setOf(BILLING_CODES_READ, BILLING_SHIFTS_READ), {})
                }
            }
            waitForIdle()
            onNodeWithTag("cashpoints-read-only").assertExists()
            onNodeWithTag("cashpoints-create").assertDoesNotExist()
            onNodeWithTag("cashpoints-edit-$CASH_POINT_1").assertDoesNotExist()
            onNodeWithTag("cashpoints-toggle-$CASH_POINT_1").assertDoesNotExist()
            onNodeWithTag("finance-tab-CODES").performClick()
            waitForIdle()
            onNodeWithTag("codes-read-only").assertExists()
            onNodeWithTag("codes-create").assertDoesNotExist()
            onNodeWithTag("codes-row-$CODE_1").assertExists()
        }

    @Test
    fun creatingACashPointFromTheTabSendsItOnceWithTheBlindCloseDefault() =
        runComposeUiTest {
            val finance = FakeFinanceRegistrySource()
            setContent {
                ZenyTheme { ManagementArea(connection(finance = finance), "s-1", setOf(BILLING_CASHPOINTS_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("cashpoints-create").performClick()
            onNodeWithTag("cashpoints-name").performTextInput("Piscina")
            onNodeWithTag("cashpoints-save").performScrollTo().performClick()
            waitForIdle()
            val sent = finance.cashPointCreates.single()
            assertEquals("Piscina", sent.name)
            assertEquals(true, sent.blindClose)
            onNodeWithTag("cashpoints-row-$CASH_POINT_NEW").assertExists()
        }

    @Test
    fun creatingACodeFromTheTabSendsTheUppercasedCodeAndTheChosenKind() =
        runComposeUiTest {
            val finance = FakeFinanceRegistrySource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(finance = finance),
                        "s-1",
                        setOf(BILLING_CODES_READ, BILLING_CODES_MANAGE),
                        {},
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("codes-create").performClick()
            onNodeWithTag("codes-code").performTextInput("lavanderia")
            onNodeWithTag("codes-name").performTextInput("Lavanderia")
            onNodeWithTag("codes-group-LAUNDRY").performScrollTo().performClick()
            onNodeWithTag("codes-save").performScrollTo().performClick()
            waitForIdle()
            val sent = finance.codeCreates.single()
            assertEquals("LAVANDERIA", sent.code)
            assertEquals("LAUNDRY", sent.revenueGroup.value)
            assertEquals("CHARGE", sent.kind.value)
            onNodeWithTag("codes-row-$CODE_NEW").assertExists()
        }
}
