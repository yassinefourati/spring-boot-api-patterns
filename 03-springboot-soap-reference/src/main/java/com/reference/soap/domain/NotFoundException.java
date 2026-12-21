package com.reference.soap.domain;

public class NotFoundException extends SoapDomainException {
    public NotFoundException(String type, Object id) { super("NOT_FOUND", type + " not found: " + id); }
    @Override public boolean isClientFault() { return true; }
}
