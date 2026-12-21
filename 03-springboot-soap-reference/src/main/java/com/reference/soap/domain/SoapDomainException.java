package com.reference.soap.domain;

/**
 * Base for failures that become SOAP faults. The code is copied into the fault detail
 * so clients can branch on it without parsing the message.
 */
public abstract class SoapDomainException extends RuntimeException {
    private final String code;
    protected SoapDomainException(String code, String message) {
        super(message);
        this.code = code;
    }
    public String getCode() { return code; }
    /** true = the client sent something wrong (soap:Client); false = server side (soap:Server). */
    public abstract boolean isClientFault();
}
