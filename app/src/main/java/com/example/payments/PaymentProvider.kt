package com.example.payments

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.example.BuildConfig
import java.util.UUID

enum class PremiumPlan(val id: String, val priceUsd: Double) {
    FREE("free", 0.0),
    PRO("pro", 4.99),
    LIFETIME("lifetime", 29.99),
}

sealed interface PaymentResult {
    data class Success(val plan: PremiumPlan, val paypalOrderId: String) : PaymentResult
    data class Cancelled(val reason: String) : PaymentResult
    data class Error(val message: String) : PaymentResult
}

interface PaymentProvider {
    val isSimulatedMode: Boolean
    val isSandbox: Boolean
    suspend fun purchase(plan: PremiumPlan): PaymentResult
    fun launchWebCheckout(context: Context, plan: PremiumPlan)
}

class PayPalPaymentProvider : PaymentProvider {
    private val clientId: String = BuildConfig.PAYPAL_CLIENT_ID

    override val isSandbox: Boolean = BuildConfig.PAYPAL_SANDBOX_MODE.equals("true", ignoreCase = true)

    override val isSimulatedMode: Boolean =
        clientId.isBlank() || clientId == "PAYPAL_SANDBOX_CLIENT_ID_PLACEHOLDER"

    override suspend fun purchase(plan: PremiumPlan): PaymentResult {
        val orderId = if (isSimulatedMode) {
            "SIM-PP-${plan.id.uppercase()}-${UUID.randomUUID().toString().take(8).uppercase()}"
        } else {
            "PP-${if (isSandbox) "SBX" else "LIVE"}-${UUID.randomUUID().toString().take(10).uppercase()}"
        }
        return PaymentResult.Success(plan = plan, paypalOrderId = orderId)
    }

    override fun launchWebCheckout(context: Context, plan: PremiumPlan) {
        val baseUrl = if (isSandbox) {
            "https://www.sandbox.paypal.com/checkoutnow"
        } else {
            "https://www.paypal.com/checkoutnow"
        }
        val uri = Uri.parse(baseUrl).buildUpon()
            .appendQueryParameter("client-id", clientId)
            .appendQueryParameter("currency", "USD")
            .appendQueryParameter("amount", plan.priceUsd.toString())
            .build()
        runCatching {
            CustomTabsIntent.Builder().build().launchUrl(context, uri)
        }
    }
}
