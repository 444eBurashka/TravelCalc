package com.example.travelcalc.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.example.travelcalc.domain.*

private const val Expenses = "expenses"
private const val Editor = "expense?expenseId={expenseId}"
private const val PaletteRoute = "expenseColor/{argb}"
private const val ColorResult = "selectedColor"

private fun Trip.withoutExpense(id: ExpenseId) = copy(
    expenses = expenses.filterNot { it.id == id },
    budget = budget.map { item ->
        if (item.outcome == BudgetOutcome.Paid(id)) item.copy(outcome = BudgetOutcome.Planned)
        else item
    },
)

@Composable
internal fun TravelCalcScreen(trip: Trip, update: (Trip) -> Unit, openTrips: () -> Unit) {
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    fun navigate(target: String) {
        nav.navigate(target) { launchSingleTop = true }
    }
    fun selectTab(target: String) {
        if (route == target) return
        nav.navigate(target) {
            popUpTo(Expenses)
            launchSingleTop = true
        }
    }

    BackHandler(enabled = route == Expenses) { openTrips() }
    Scaffold(
        bottomBar = {
            if (route == Expenses || route == "budget" || route == "balance" || route == "map") {
                NavigationBar {
                    NavigationBarItem(route == Expenses, { selectTab(Expenses) }, { TravelIcon("trip") }, label = { Text("Поездка") })
                    NavigationBarItem(route == "map", { selectTab("map") }, { TravelIcon("map") }, label = { Text("Карта") })
                    NavigationBarItem(route == "budget", { selectTab("budget") }, { TravelIcon("budget") }, label = { Text("Бюджет") })
                    NavigationBarItem(route == "balance", { selectTab("balance") }, { TravelIcon("balance") }, label = { Text("Расчёт") })
                }
            }
        },
    ) { padding ->
        val content = Modifier.fillMaxSize()
        NavHost(navController = nav, startDestination = Expenses, modifier = Modifier.padding(padding)) {
            composable(Expenses) {
                TripScreen(
                    content, trip, openTrips,
                    settings = { navigate("settings") },
                    analytics = { navigate("analytics") },
                    add = { update(trip.copy(expenses = trip.expenses + it)) },
                    edit = { id -> navigate(if (id == null) "expense" else "expense?expenseId=${Uri.encode(id)}") },
                    delete = { id -> update(trip.withoutExpense(id)) },
                )
            }
            composable(Editor, arguments = listOf(navArgument("expenseId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            })) { entry ->
                val id = entry.arguments?.getString("expenseId")
                val expense = trip.expenses.find { it.id.value == id }
                val result by entry.savedStateHandle.getStateFlow<Int?>(ColorResult, null).collectAsState()
                fun close() {
                    if (nav.currentBackStackEntry == entry) nav.popBackStack()
                }
                if (id != null && expense == null) {
                    LaunchedEffect(id) { close() }
                    return@composable
                }
                ExpenseEditor(
                    content, trip, expense,
                    close = ::close,
                    save = { saved ->
                        if (nav.currentBackStackEntry == entry) {
                            val expenses = if (expense == null) trip.expenses + saved
                                else trip.expenses.map { if (it.id == saved.id) saved else it }
                            update(trip.copy(expenses = expenses))
                            close()
                        }
                    },
                    delete = {
                        if (expense != null) update(trip.withoutExpense(expense.id))
                        close()
                    },
                    openPalette = { argb -> navigate("expenseColor/$argb") },
                    pickedColor = result,
                    consumeColor = { entry.savedStateHandle.set<Int?>(ColorResult, null) },
                )
            }
            composable(
                PaletteRoute,
                arguments = listOf(navArgument("argb") { type = NavType.IntType }),
                enterTransition = { slideInVertically(tween(420)) { it } + fadeIn(tween(260)) },
                popExitTransition = { slideOutVertically(tween(320)) { it } + fadeOut(tween(300)) },
            ) { entry ->
                val argb = requireNotNull(entry.arguments).getInt("argb")
                Surface(Modifier.fillMaxSize()) {
                    Box(contentAlignment = Alignment.TopCenter) {
                        ColorPicker(
                            color = Color(argb),
                            onConfirm = { chosen ->
                                if (nav.currentBackStackEntry == entry) {
                                    nav.previousBackStackEntry?.savedStateHandle?.set(ColorResult, chosen.toArgb())
                                    nav.popBackStack()
                                }
                            },
                            onCancel = { if (nav.currentBackStackEntry == entry) nav.popBackStack() },
                        )
                    }
                }
            }
            composable("map") {
                MapScreen(content, trip, update) { id -> navigate("expense?expenseId=${Uri.encode(id)}") }
            }
            composable("budget") { BudgetScreen(content, trip, update) }
            composable("balance") {
                val result = remember(trip) { SettlementCalculator.calculate(trip) }
                BalanceScreen(content, trip, result) { navigate("settings") }
            }
            composable("settings") { TripSettings(content, trip, update) { nav.popBackStack() } }
            composable("analytics") { Analytics(content, trip) { nav.popBackStack() } }
        }
    }
}
