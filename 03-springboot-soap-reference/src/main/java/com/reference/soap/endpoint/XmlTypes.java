package com.reference.soap.endpoint;

import com.reference.soap.domain.BusinessRuleException;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;
import java.time.OffsetDateTime;
import java.util.GregorianCalendar;
import java.util.UUID;

final class XmlTypes {
    private static final DatatypeFactory FACTORY;
    static {
        try { FACTORY = DatatypeFactory.newInstance(); }
        catch (DatatypeConfigurationException e) { throw new ExceptionInInitializerError(e); }
    }
    private XmlTypes() {}

    static XMLGregorianCalendar dateTime(OffsetDateTime t) {
        return t == null ? null : FACTORY.newXMLGregorianCalendar(GregorianCalendar.from(t.toZonedDateTime()));
    }

    /** XSD already validated the format; this guards direct calls and tests. */
    static UUID uuid(String s) {
        try { return UUID.fromString(s); }
        catch (IllegalArgumentException e) { throw new BusinessRuleException("INVALID_ID", "Not a UUID: " + s); }
    }

    static int page(Integer p) { return p == null ? 0 : Math.max(p, 0); }
    static int size(Integer s) { return s == null ? 20 : s; }
}
