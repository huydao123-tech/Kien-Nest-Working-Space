package com.cowork.business.service;

import com.cowork.business.service.RefundService.RefundCommand;
import com.cowork.dataaccess.integration.PaymentGateway;
import com.cowork.dataaccess.valueobject.Money;
import com.cowork.support.TestCaseLogRule;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit test {@link RefundProcessingService}: gọi cổng hoàn tiền ngoài transaction (thanh-toan.md). */
public class RefundProcessingServiceTest {

    private static final Long REFUND_ID = 9L;

    @Rule
    public final TestCaseLogRule log = new TestCaseLogRule();

    private RefundService refunds;
    private PaymentGateway gateway;
    private RefundProcessingService service;

    @Before
    public void setUp() {
        refunds = mock(RefundService.class);
        gateway = mock(PaymentGateway.class);
        service = new RefundProcessingService(refunds, gateway);
        when(refunds.begin(REFUND_ID)).thenReturn(Optional.of(new RefundCommand(REFUND_ID, "refund-9", "TXN-1", Money.vnd(50_000))));
    }

    // Viewpoint: VP3, VP7
    @Test
    public void test_process_GatewaySucceeds_001() {
        // Cổng hoàn xong: ghi mã hoàn của cổng.
        when(gateway.refund("refund-9", "TXN-1", Money.vnd(50_000))).thenReturn("RF-1");
        log.input("refundId = {}", REFUND_ID);

        service.process(REFUND_ID);

        ArgumentCaptor<String> id = ArgumentCaptor.forClass(String.class);
        verify(refunds).succeed(eq(REFUND_ID), id.capture());
        log.output("gatewayRefundId = {}", id.getValue());
        assertEquals("RF-1", id.getValue());
        verify(refunds, never()).fail(anyLong(), anyString());
    }

    // Viewpoint: VP9
    @Test
    public void test_process_GatewayFails_002() {
        // Cổng lỗi: ghi lỗi để thử lần sau, không báo thành công.
        when(gateway.refund(anyString(), anyString(), any())).thenThrow(new IllegalStateException("timeout"));
        log.input("refundId = {}", REFUND_ID);

        service.process(REFUND_ID);

        ArgumentCaptor<String> error = ArgumentCaptor.forClass(String.class);
        verify(refunds).fail(eq(REFUND_ID), error.capture());
        log.output("error = {}", error.getValue());
        assertEquals("timeout", error.getValue());
        verify(refunds, never()).succeed(anyLong(), anyString());
    }

    // Viewpoint: VP7
    @Test
    public void test_process_NotReady_003() {
        // Người khác đã nhận xử lý (begin trả rỗng): không gọi cổng.
        when(refunds.begin(REFUND_ID)).thenReturn(Optional.empty());
        log.input("refundId = {}", REFUND_ID);

        service.process(REFUND_ID);

        verify(gateway, never()).refund(anyString(), anyString(), any());
        boolean called = false;
        log.output("gatewayCalled = {}", called);
        assertEquals(false, called);
    }
}
