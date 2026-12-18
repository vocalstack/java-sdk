package com.vocalstack;

import com.vocalstack.model.AutoTopUpSettings;
import com.vocalstack.model.AutoTopUpView;
import com.vocalstack.model.BillingDetails;
import com.vocalstack.model.BillingView;
import com.vocalstack.model.ChargePage;
import com.vocalstack.model.CheckPromoCode;
import com.vocalstack.model.CheckoutView;
import com.vocalstack.model.CreateCheckout;
import com.vocalstack.model.LedgerPage;
import com.vocalstack.model.LowBalanceAlertSettings;
import com.vocalstack.model.LowBalanceAlertView;
import com.vocalstack.model.PaymentDocument;
import com.vocalstack.model.PaymentMethodList;
import com.vocalstack.model.PaymentPage;
import com.vocalstack.model.PlanList;
import com.vocalstack.model.PortalLink;
import com.vocalstack.model.PromoCodeView;
import com.vocalstack.model.SetInterval;
import com.vocalstack.model.SubscriptionView;
import com.vocalstack.model.UsageChargePage;
import com.vocalstack.model.UsageReport;
import com.vocalstack.model.YearlyOptIn;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class Billing {
    private final Transport t;

    Billing(Transport t) {
        this.t = t;
    }

    public static final class UsageQuery {
        private @Nullable String startDate;
        private @Nullable String endDate;
        private @Nullable String tz;
        private @Nullable String kind;
        private @Nullable String source;
        private @Nullable String cursor;
        private @Nullable Integer limit;

        public static UsageQuery create() {
            return new UsageQuery();
        }

        public UsageQuery startDate(@Nullable String startDate) {
            this.startDate = startDate;
            return this;
        }

        public UsageQuery endDate(@Nullable String endDate) {
            this.endDate = endDate;
            return this;
        }

        public UsageQuery tz(@Nullable String tz) {
            this.tz = tz;
            return this;
        }

        public UsageQuery kind(@Nullable String kind) {
            this.kind = kind;
            return this;
        }

        public UsageQuery source(@Nullable String source) {
            this.source = source;
            return this;
        }

        public UsageQuery cursor(@Nullable String cursor) {
            this.cursor = cursor;
            return this;
        }

        public UsageQuery limit(@Nullable Integer limit) {
            this.limit = limit;
            return this;
        }
    }

    public CompletableFuture<BillingView> getAsync() {
        return t.json(Req.get("/v1/billing"), BillingView.class);
    }

    public BillingView get() {
        return Futures.await(getAsync());
    }

    public CompletableFuture<PlanList> plansAsync() {
        return t.json(Req.get("/v1/billing/plans"), PlanList.class);
    }

    public PlanList plans() {
        return Futures.await(plansAsync());
    }

    public CompletableFuture<LedgerPage> ledgerAsync(@Nullable String cursor, @Nullable Integer limit) {
        return t.json(Req.get("/v1/billing/ledger").q("cursor", cursor).q("limit", limit), LedgerPage.class);
    }

    public LedgerPage ledger(@Nullable String cursor, @Nullable Integer limit) {
        return Futures.await(ledgerAsync(cursor, limit));
    }

    public LedgerPage ledger() {
        return ledger(null, null);
    }

    public CompletableFuture<ChargePage> chargesAsync(@Nullable String cursor, @Nullable Integer limit) {
        return t.json(Req.get("/v1/billing/charges").q("cursor", cursor).q("limit", limit), ChargePage.class);
    }

    public ChargePage charges(@Nullable String cursor, @Nullable Integer limit) {
        return Futures.await(chargesAsync(cursor, limit));
    }

    public ChargePage charges() {
        return charges(null, null);
    }

    public CompletableFuture<CheckoutView> createCheckoutAsync(CreateCheckout checkout, @Nullable RequestOptions request) {
        return t.json(Req.post("/v1/billing/checkouts").body(checkout).idem(request), CheckoutView.class);
    }

    public CheckoutView createCheckout(CreateCheckout checkout, @Nullable RequestOptions request) {
        return Futures.await(createCheckoutAsync(checkout, request));
    }

    public CheckoutView createCheckout(CreateCheckout checkout) {
        return createCheckout(checkout, null);
    }

    public CompletableFuture<CheckoutView> getCheckoutAsync(String id) {
        return t.json(Req.get("/v1/billing/checkouts/" + Req.seg(id)), CheckoutView.class);
    }

    public CheckoutView getCheckout(String id) {
        return Futures.await(getCheckoutAsync(id));
    }

    public CompletableFuture<SubscriptionView> cancelSubscriptionAsync() {
        return t.json(Req.post("/v1/billing/subscription/cancel"), SubscriptionView.class);
    }

    public SubscriptionView cancelSubscription() {
        return Futures.await(cancelSubscriptionAsync());
    }

    public CompletableFuture<SubscriptionView> uncancelSubscriptionAsync() {
        return t.json(Req.post("/v1/billing/subscription/uncancel"), SubscriptionView.class);
    }

    public SubscriptionView uncancelSubscription() {
        return Futures.await(uncancelSubscriptionAsync());
    }

    public CompletableFuture<AutoTopUpView> setAutoTopUpAsync(AutoTopUpSettings settings) {
        return t.json(Req.put("/v1/billing/auto-top-up").body(settings), AutoTopUpView.class);
    }

    public AutoTopUpView setAutoTopUp(AutoTopUpSettings settings) {
        return Futures.await(setAutoTopUpAsync(settings));
    }

    public CompletableFuture<PortalLink> portalAsync() {
        return t.json(Req.get("/v1/billing/portal"), PortalLink.class);
    }

    public PortalLink portal() {
        return Futures.await(portalAsync());
    }

    public CompletableFuture<AutoTopUpView> retryAutoTopUpAsync() {
        return t.json(Req.post("/v1/billing/auto-top-up/retry"), AutoTopUpView.class);
    }

    public AutoTopUpView retryAutoTopUp() {
        return Futures.await(retryAutoTopUpAsync());
    }

    public CompletableFuture<LowBalanceAlertView> setLowBalanceAlertAsync(LowBalanceAlertSettings settings) {
        return t.json(Req.put("/v1/billing/low-balance-alert").body(settings), LowBalanceAlertView.class);
    }

    public LowBalanceAlertView setLowBalanceAlert(LowBalanceAlertSettings settings) {
        return Futures.await(setLowBalanceAlertAsync(settings));
    }

    public CompletableFuture<SubscriptionView> setIntervalAsync(SetInterval body) {
        return t.json(Req.post("/v1/billing/subscription/interval").body(body), SubscriptionView.class);
    }

    public SubscriptionView setInterval(SetInterval body) {
        return Futures.await(setIntervalAsync(body));
    }

    public CompletableFuture<SubscriptionView> optInYearlyAsync(YearlyOptIn body) {
        return t.json(Req.post("/v1/billing/subscription/yearly-opt-in").body(body), SubscriptionView.class);
    }

    public SubscriptionView optInYearly(YearlyOptIn body) {
        return Futures.await(optInYearlyAsync(body));
    }

    public CompletableFuture<SubscriptionView> unsetIntervalAsync() {
        return t.json(Req.delete("/v1/billing/subscription/interval"), SubscriptionView.class);
    }

    public SubscriptionView unsetInterval() {
        return Futures.await(unsetIntervalAsync());
    }

    public CompletableFuture<UsageReport> usageAsync(@Nullable UsageQuery query) {
        UsageQuery q = query == null ? new UsageQuery() : query;
        return t.json(Req.get("/v1/billing/usage").q("startDate", q.startDate).q("endDate", q.endDate).q("tz", q.tz), UsageReport.class);
    }

    public UsageReport usage(@Nullable UsageQuery query) {
        return Futures.await(usageAsync(query));
    }

    public UsageReport usage() {
        return usage(null);
    }

    public CompletableFuture<UsageChargePage> usageChargesAsync(@Nullable UsageQuery query) {
        UsageQuery q = query == null ? new UsageQuery() : query;
        Req r = Req.get("/v1/billing/usage/charges")
                .q("startDate", q.startDate)
                .q("endDate", q.endDate)
                .q("tz", q.tz)
                .q("kind", q.kind)
                .q("source", q.source)
                .q("cursor", q.cursor)
                .q("limit", q.limit);
        return t.json(r, UsageChargePage.class);
    }

    public UsageChargePage usageCharges(@Nullable UsageQuery query) {
        return Futures.await(usageChargesAsync(query));
    }

    public UsageChargePage usageCharges() {
        return usageCharges(null);
    }

    public CompletableFuture<PaymentPage> paymentsAsync(@Nullable String cursor, @Nullable Integer limit) {
        return t.json(Req.get("/v1/billing/payments").q("cursor", cursor).q("limit", limit), PaymentPage.class);
    }

    public PaymentPage payments(@Nullable String cursor, @Nullable Integer limit) {
        return Futures.await(paymentsAsync(cursor, limit));
    }

    public PaymentPage payments() {
        return payments(null, null);
    }

    public CompletableFuture<PaymentDocument> paymentDocumentAsync(String id) {
        return t.json(Req.get("/v1/billing/payments/" + Req.seg(id) + "/document"), PaymentDocument.class);
    }

    public PaymentDocument paymentDocument(String id) {
        return Futures.await(paymentDocumentAsync(id));
    }

    public CompletableFuture<PaymentMethodList> paymentMethodsAsync() {
        return t.json(Req.get("/v1/billing/payment-methods"), PaymentMethodList.class);
    }

    public PaymentMethodList paymentMethods() {
        return Futures.await(paymentMethodsAsync());
    }

    public CompletableFuture<Void> deletePaymentMethodAsync(String id) {
        return t.none(Req.delete("/v1/billing/payment-methods/" + Req.seg(id)));
    }

    public void deletePaymentMethod(String id) {
        Futures.await(deletePaymentMethodAsync(id));
    }

    public CompletableFuture<PortalLink> managePaymentMethodsAsync() {
        return t.json(Req.post("/v1/billing/payment-methods/manage"), PortalLink.class);
    }

    public PortalLink managePaymentMethods() {
        return Futures.await(managePaymentMethodsAsync());
    }

    public CompletableFuture<BillingDetails> detailsAsync() {
        return t.json(Req.get("/v1/billing/details"), BillingDetails.class);
    }

    public BillingDetails details() {
        return Futures.await(detailsAsync());
    }

    public CompletableFuture<BillingDetails> setDetailsAsync(BillingDetails details) {
        return t.json(Req.put("/v1/billing/details").body(details), BillingDetails.class);
    }

    public BillingDetails setDetails(BillingDetails details) {
        return Futures.await(setDetailsAsync(details));
    }

    public CompletableFuture<PromoCodeView> checkPromoCodeAsync(CheckPromoCode body) {
        return t.json(Req.post("/v1/billing/promo-codes/check").body(body), PromoCodeView.class);
    }

    public PromoCodeView checkPromoCode(CheckPromoCode body) {
        return Futures.await(checkPromoCodeAsync(body));
    }
}
