package com.shramii.controller;

import com.shramii.dto.CreatePaymentResponse;
import com.shramii.dto.PaymentMessageResponse;
import com.shramii.dto.PaymentResponse;
import com.shramii.dto.VerifyPaymentRequest;
import com.shramii.security.AuthenticatedUser;
import com.shramii.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping("/orders/{orderId}/create")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<CreatePaymentResponse> createPayment(
            @PathVariable Long orderId,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(paymentService.createPayment(orderId, currentUser));
    }

    @PostMapping("/verify")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<PaymentResponse> verifyPayment(
            @Valid @RequestBody VerifyPaymentRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(paymentService.verifyPayment(request, currentUser));
    }

    @PostMapping("/webhook")
    public ResponseEntity<Void> handleWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "Stripe-Signature", required = false) String signatureHeader
    ) {
        paymentService.handleWebhook(payload, signatureHeader);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/success")
    public ResponseEntity<PaymentMessageResponse> success() {
        return ResponseEntity.ok(
                new PaymentMessageResponse("Payment received, confirmation is processed securely on the server")
        );
    }

    @GetMapping("/cancel")
    public ResponseEntity<PaymentMessageResponse> cancel() {
        return ResponseEntity.ok(new PaymentMessageResponse("Payment cancelled"));
    }
}
