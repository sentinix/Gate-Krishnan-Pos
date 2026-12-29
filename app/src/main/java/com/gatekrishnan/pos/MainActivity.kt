package com.gatekrishnan.pos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private val vm: PosViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // a web report's PDF is drawn from a whole page (not only what is on screen): this must be set before the first WebView
        if (android.os.Build.VERSION.SDK_INT >= 21) android.webkit.WebView.enableSlowWholeDocumentDraw()
        setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * 1.15f)) {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF2E7D32), secondary = Color(0xFFEF6C00), background = Color(0xFFF4F7F2))) {
                if (!vm.signedIn) LoginScreen(vm) else when (vm.screen) {
                    "retail" -> PosScreen(vm)
                    "arrival" -> ArrivalScreen(vm)
                    "register" -> ArrivalRegisterScreen(vm)
                    "loads" -> LoadInvoiceScreen(vm)
                    "order" -> OrderBillScreen(vm)
                    "payment" -> PaymentScreen(vm)
                    "trays" -> TrayScreen(vm)
                    "report" -> ReportScreen(vm)
                    "bills" -> BillsScreen(vm)
                    "loadstock" -> LoadStockScreen(vm)
                    "vyapari" -> VyapariScreen(vm)
                    "dailysummary" -> DailySummaryScreen(vm)
                    "dues" -> DuesScreen(vm)
                    "farmerpay" -> FarmerPaymentsScreen(vm)
                    "expenses" -> ExpensesScreen(vm)
                    "vrent" -> VehicleRentScreen(vm)
                    "stockbal" -> StockBalanceScreen(vm)
                    "recent" -> RecentArrivalsScreen(vm)
                    "requests" -> ChangeRequestsScreen(vm)
                    "m:supplier", "m:customer", "m:transport" -> androidx.compose.runtime.key(vm.screen) { PartyListScreen(vm, vm.screen.removePrefix("m:")) }
                    "items" -> ItemListScreen(vm)
                    "rates" -> RatesScreen(vm)
                    "vsettings" -> VegSettingsScreen(vm)
                    "stock" -> StockScreen(vm)
                    "wastage" -> WastageScreen(vm)
                    "returns" -> ReturnsScreen(vm)
                    "dashboard" -> DashboardScreen(vm)
                    "pending" -> PendingPattisScreen(vm)
                    "salesentry" -> SalesEntryScreen(vm)
                    "ratefix" -> RateFixingScreen(vm)
                    "creditbill" -> CreditBillScreen(vm)
                    "pattis" -> PattiListScreen(vm)
                    "invoice" -> androidx.compose.runtime.key(vm.invoiceId) { InvoicePageScreen(vm) }
                    "return" -> androidx.compose.runtime.key(vm.returnId) { ReturnPageScreen(vm) }
                    "newreturn" -> ReturnFormScreen(vm)
                    "batch" -> androidx.compose.runtime.key(vm.batchId) { BatchPageScreen(vm) }
                    "pattiform" -> androidx.compose.runtime.key(vm.pattiId) { PattiFormScreen(vm) }
                    "buydeliver" -> BuyDeliverScreen(vm)
                    "upload" -> androidx.compose.runtime.key(vm.uploadKind) { UploadScreen(vm) }
                    "patti" -> androidx.compose.runtime.key(vm.pattiId) { PattiPageScreen(vm) }
                    "party" -> androidx.compose.runtime.key(vm.partyId) { PartyPageScreen(vm) }
                    "billing" -> androidx.compose.runtime.key(vm.billArrival) { BillingScreen(vm) }
                    "farmerpatti" -> androidx.compose.runtime.key(vm.pattiVendor + "|" + vm.pattiDay + "|" + vm.pattiArrivals) { FarmerPattiScreen(vm) }
                    else -> if (vm.screen.startsWith("rep:")) androidx.compose.runtime.key(vm.screen) { NativeReportScreen(vm, vm.screen.removePrefix("rep:")) }
                    else if (vm.screen.startsWith("web:")) androidx.compose.runtime.key(vm.screen) { WebScreen(vm, vm.screen.removePrefix("web:")) } else HomeScreen(vm)
                }
                if (vm.signedIn) PaperDialog(vm)
                // office hours: checked again every minute, so the menus close at the closing time (and open in the morning) without restarting the app, as the web
                androidx.compose.runtime.LaunchedEffect(vm.signedIn) { while (vm.signedIn) { kotlinx.coroutines.delay(60_000); vm.recheckAccess() } }
                androidx.activity.compose.BackHandler(vm.signedIn && vm.screen != "home" && !vm.screen.startsWith("web:")) { vm.screen = "home" }
            }
            }
        }
    }
}
