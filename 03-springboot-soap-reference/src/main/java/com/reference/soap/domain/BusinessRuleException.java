package com.reference.soap.domain;

public class BusinessRuleException extends SoapDomainException {
    public BusinessRuleException(String code, String message) { super(code, message); }
    @Override public boolean isClientFault() { return true; }
}
