package com.jnapanam.sportszone.payment.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jnapanam.sportszone.common.exception.BadRequestException;
import com.jnapanam.sportszone.payment.config.PaymentProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RazorpayGatewayInputValidationTest {
    private RazorpayGateway gateway() {
        return new RazorpayGateway(
                new PaymentProperties("razorpay", "rzp_test_key", "secret", "webhook-secret", "INR"),
                new ObjectMapper());
    }

    @Test
    void constructorFailsClosedWhenAnyRequiredCredentialIsMissing() {
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> new RazorpayGateway(
                        new PaymentProperties("razorpay", null, "secret", "webhook", "INR"), new ObjectMapper())),
                () -> assertThrows(IllegalStateException.class, () -> new RazorpayGateway(
                        new PaymentProperties("razorpay", "key", " ", "webhook", "INR"), new ObjectMapper())),
                () -> assertThrows(IllegalStateException.class, () -> new RazorpayGateway(
                        new PaymentProperties("razorpay", "key", "secret", null, "INR"), new ObjectMapper()))
        );
    }

    @Test
    void refundRejectsInvalidPaymentIdsAmountsAndRequestReferencesBeforeNetworkAccess() {
        RazorpayGateway gateway = gateway();
        assertAll(
                () -> assertThrows(BadRequestException.class, () -> gateway.refund(null, 100, "reason", "request-1234")),
                () -> assertThrows(BadRequestException.class, () -> gateway.refund("pay_bad-id", 100, "reason", "request-1234")),
                () -> assertThrows(BadRequestException.class, () -> gateway.refund("pay_valid123", 99, "reason", "request-1234")),
                () -> assertThrows(BadRequestException.class, () -> gateway.refund("pay_valid123", 100, "reason", null)),
                () -> assertThrows(BadRequestException.class, () -> gateway.refund("pay_valid123", 100, "reason", "short")),
                () -> assertThrows(BadRequestException.class, () -> gateway.refund("pay_valid123", 100, "reason", "invalid reference!"))
        );
    }

    @Test
    void paymentAndWebhookSignaturesRequireExactConstantTimeComparableValues() {
        RazorpayGateway gateway = gateway();
        String paymentSignature = SignatureSupport.hmac("order_123|pay_456", "secret");
        String webhookSignature = SignatureSupport.hmac("{\\"event\\":\\"payment.captured\\"}", "webhook-secret");

        assertAll(
                () -> assertTrue(gateway.verifyPayment("order_123", "pay_456", paymentSignature)),
                () -> assertFalse(gateway.verifyPayment("order_123", "pay_456", paymentSignature.toUpperCase())),
                () -> assertFalse(gateway.verifyPayment("order_123", "pay_456", null)),
                () -> assertTrue(gateway.verifyWebhook("{\\"event\\":\\"payment.captured\\"}", webhookSignature)),
                () -> assertFalse(gateway.verifyWebhook("{\\"event\\":\\"payment.failed\\"}", webhookSignature)),
                () -> assertFalse(gateway.verifyWebhook("{\\"event\\":\\"payment.captured\\"}", null))
        );
    }

    @Test
    void paymentLookupRejectsMalformedIdsWithoutCallingProvider() {
        RazorpayGateway gateway = gateway();
        assertAll(
                () -> assertThrows(BadRequestException.class, () -> gateway.fetchPayment(null)),
                () -> assertThrows(BadRequestException.class, () -> gateway.fetchPayment("")),
                () -> assertThrows(BadRequestException.class, () -> gateway.fetchPayment("payment_123")),
                () -> assertThrows(BadRequestException.class, () -> gateway.fetchPayment("pay_invalid-id"))
        );
    }

    @Test
    void exposesOnlyConfiguredProviderAndPublicKey() {
        RazorpayGateway gateway = gateway();
        assertEquals("RAZORPAY", gateway.provider());
        assertEquals("rzp_test_key", gateway.publicKey());
    }
}
