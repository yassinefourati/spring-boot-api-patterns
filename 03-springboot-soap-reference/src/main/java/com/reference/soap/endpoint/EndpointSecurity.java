package com.reference.soap.endpoint;

import com.reference.soap.domain.SoapDomainException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Role checks inside SOAP endpoints. The HTTP filter chain already guarantees an authenticated
 * caller on /ws/**; this adds operation-level RBAC and turns a denial into a SOAP Client fault.
 */
@Component
public class EndpointSecurity {

    public static class ForbiddenException extends SoapDomainException {
        public ForbiddenException(String role) { super("FORBIDDEN", "Operation requires role " + role); }
        @Override public boolean isClientFault() { return true; }
    }

    public void requireRole(String role) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean ok = auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
        if (!ok) throw new ForbiddenException(role);
    }
}
