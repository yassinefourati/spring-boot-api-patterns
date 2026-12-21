package com.reference.rest.infrastructure.metrics;

import com.reference.rest.infrastructure.adapter.in.web.dto.request.StockAdjustmentRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * AOP aspect that records metrics on key service method outcomes
 * without polluting service classes with metrics code.
 *
 * Intercepts:
 *  - AuthService.login()         → loginSuccess / loginFailure
 *  - AuthService.refreshToken()  → tokenRefresh
 *  - AuthService.logout()        → logout
 *  - UserService.createUser()    → userCreated
 *  - ProductService.*()          → product operations
 *  - StockController.*()         → stock adjustments
 */
@Aspect
@Component
public class MetricsAspect {

    private static final Logger log = LoggerFactory.getLogger(MetricsAspect.class);

    private final ApplicationMetrics metrics;

    public MetricsAspect(ApplicationMetrics metrics) {
        this.metrics = metrics;
    }

    // ── Auth ──────────────────────────────────────────────────────────────────

    @Around("execution(* com.reference.rest.application.service.AuthService.login(..))")
    public Object measureLogin(ProceedingJoinPoint pjp) throws Throwable {
        try {
            Object result = pjp.proceed();
            metrics.recordLoginSuccess();
            return result;
        } catch (org.springframework.security.authentication.BadCredentialsException e) {
            metrics.recordLoginFailure("bad_credentials");
            throw e;
        } catch (org.springframework.security.authentication.DisabledException e) {
            metrics.recordLoginFailure("account_disabled");
            throw e;
        } catch (org.springframework.security.authentication.LockedException e) {
            metrics.recordLoginFailure("account_locked");
            throw e;
        } catch (Exception e) {
            metrics.recordLoginFailure("unknown");
            throw e;
        }
    }

    @AfterReturning("execution(* com.reference.rest.application.service.AuthService.refreshToken(..))")
    public void afterRefresh() { metrics.recordTokenRefresh(); }

    @AfterReturning("execution(* com.reference.rest.application.service.AuthService.logout(..))")
    public void afterLogout() { metrics.recordLogout(); }

    // Detect token theft — watch for specific exception message
    @AfterThrowing(
        pointcut = "execution(* com.reference.rest.application.service.AuthService.refreshToken(..))",
        throwing = "ex")
    public void onRefreshException(Exception ex) {
        if (ex instanceof com.reference.rest.domain.exception.BusinessException be && "TOKEN_REUSE".equals(be.getErrorCode())) {
            metrics.recordTokenTheftDetected();
            log.error("SECURITY ALERT: Token theft detected — all user sessions revoked");
        }
    }

    @AfterReturning("execution(* com.reference.rest.application.service.AuthService.verifyEmail(..))")
    public void afterEmailVerify() { metrics.recordEmailVerification(true); }

    @AfterThrowing(
        pointcut = "execution(* com.reference.rest.application.service.AuthService.verifyEmail(..))",
        throwing = "ex")
    public void afterEmailVerifyFail(Exception ex) { metrics.recordEmailVerification(false); }

    @AfterReturning("execution(* com.reference.rest.application.service.AuthService.resetPassword(..))")
    public void afterPasswordReset() { metrics.recordPasswordReset(); }

    // ── User ──────────────────────────────────────────────────────────────────

    @AfterReturning("execution(* com.reference.rest.application.service.UserService.createUser(..))")
    public void afterCreateUser() { metrics.recordUserCreated(); }

    // ── Product ───────────────────────────────────────────────────────────────

    @AfterReturning("execution(* com.reference.rest.application.service.ProductService.createProduct(..))")
    public void afterCreateProduct() { metrics.recordProductOperation("create"); }

    @AfterReturning("execution(* com.reference.rest.application.service.ProductService.updateProduct(..))"
        + " || execution(* com.reference.rest.application.service.ProductService.patchProduct(..))")
    public void afterUpdateProduct() { metrics.recordProductOperation("update"); }

    @AfterReturning("execution(* com.reference.rest.application.service.ProductService.deleteProduct(..))")
    public void afterDeleteProduct() { metrics.recordProductOperation("delete"); }

    @AfterReturning("execution(* com.reference.rest.application.service.ProductService.bulkCreateProducts(..))")
    public void afterBulkCreate() { metrics.recordProductOperation("bulk_create"); }

    // ── Stock ─────────────────────────────────────────────────────────────────

    private static final String STOCK = "execution(* com.reference.rest.infrastructure.adapter.in.web.controller.StockController.";

    @AfterReturning(STOCK + "adjust(..)) && args(*, request)")
    public void afterStockAdjust(StockAdjustmentRequest request) { metrics.recordStockAdjustment("adjust", request.getQuantity()); }

    @AfterReturning(STOCK + "reserve(..)) && args(*, quantity, *)")
    public void afterStockReserve(int quantity) { metrics.recordStockAdjustment("reserve", quantity); }

    @AfterReturning(STOCK + "release(..)) && args(*, quantity, *)")
    public void afterStockRelease(int quantity) { metrics.recordStockAdjustment("release", quantity); }
}
