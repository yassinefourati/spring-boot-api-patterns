package com.reference.soap.config;

import com.reference.soap.domain.SoapDomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.ws.context.MessageContext;
import org.springframework.ws.soap.SoapBody;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.SoapMessage;
import org.springframework.ws.soap.server.endpoint.AbstractSoapFaultDefinitionExceptionResolver;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;

import javax.xml.namespace.QName;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Turns exceptions into SOAP 1.1 faults with a machine-readable detail:
 * <pre>
 * &lt;detail&gt;&lt;err:code&gt;NOT_FOUND&lt;/err:code&gt;&lt;err:timestamp&gt;...&lt;/err:timestamp&gt;&lt;/detail&gt;
 * </pre>
 * Domain errors become soap:Client faults; anything unexpected becomes soap:Server with only an errorId.
 */
@Component
public class SoapFaultResolver extends AbstractSoapFaultDefinitionExceptionResolver {

    private static final Logger log = LoggerFactory.getLogger(SoapFaultResolver.class);
    private static final String ERR_NS = "http://reference.com/soap/errors";

    public SoapFaultResolver() {
        setOrder(Ordered.HIGHEST_PRECEDENCE);
    }

    @Override
    protected SoapFaultDefinition getFaultDefinition(Object endpoint, Exception ex) {
        SoapFaultDefinition def = new SoapFaultDefinition();
        def.setLocale(Locale.ENGLISH);
        if (ex instanceof SoapDomainException d) {
            def.setFaultCode(d.isClientFault() ? SoapFaultDefinition.CLIENT : SoapFaultDefinition.SERVER);
            def.setFaultStringOrReason(d.getMessage());
        } else if (ex instanceof OptimisticLockingFailureException) {
            def.setFaultCode(SoapFaultDefinition.CLIENT);
            def.setFaultStringOrReason("Concurrent update, please retry");
        } else {
            def.setFaultCode(SoapFaultDefinition.SERVER);
            def.setFaultStringOrReason("Internal error");
        }
        return def;
    }

    @Override
    protected void customizeFault(Object endpoint, Exception ex, SoapFault fault) {
        String code;
        if (ex instanceof SoapDomainException d) {
            code = d.getCode();
        } else if (ex instanceof OptimisticLockingFailureException) {
            code = "CONFLICT";
        } else {
            code = "INTERNAL_ERROR";
            String errorId = UUID.randomUUID().toString();
            log.error("SOAP endpoint failure errorId={}", errorId, ex);
            fault.addFaultDetail().addFaultDetailElement(new QName(ERR_NS, "errorId", "err")).addText(errorId);
        }
        SoapFaultDetail detail = fault.getFaultDetail() != null ? fault.getFaultDetail() : fault.addFaultDetail();
        detail.addFaultDetailElement(new QName(ERR_NS, "code", "err")).addText(code);
        detail.addFaultDetailElement(new QName(ERR_NS, "timestamp", "err")).addText(Instant.now().toString());
    }
}
