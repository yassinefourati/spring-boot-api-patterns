package com.reference.soap.endpoint;

import com.reference.soap.application.CatalogService;
import com.reference.soap.customers.*;
import com.reference.soap.domain.CustomerEntity;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

/** Customer service — WSDL at /ws/customers.wsdl, endpoint POST /ws. */
@Endpoint
public class CustomerEndpoint {

    static final String NS = "http://reference.com/soap/customers";
    private final CatalogService service;

    public CustomerEndpoint(CatalogService service) {
        this.service = service;
    }

    @PayloadRoot(namespace = NS, localPart = "GetCustomerRequest")
    @ResponsePayload
    public GetCustomerResponse get(@RequestPayload GetCustomerRequest req) {
        GetCustomerResponse res = new GetCustomerResponse();
        res.setCustomer(toXml(service.customer(XmlTypes.uuid(req.getId()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "ListCustomersRequest")
    @ResponsePayload
    public ListCustomersResponse list(@RequestPayload ListCustomersRequest req) {
        var page = service.customers(PageRequest.of(XmlTypes.page(req.getPage()), XmlTypes.size(req.getSize()), Sort.by("lastName", "firstName")));
        ListCustomersResponse res = new ListCustomersResponse();
        page.forEach(c -> res.getCustomer().add(toXml(c)));
        res.setTotalCount(page.getTotalElements());
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "CreateCustomerRequest")
    @ResponsePayload
    public CreateCustomerResponse create(@RequestPayload CreateCustomerRequest req) {
        CreateCustomerResponse res = new CreateCustomerResponse();
        res.setCustomer(toXml(service.createCustomer(
            new CatalogService.NewCustomer(req.getFirstName(), req.getLastName(), req.getEmail(), req.getPhone()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "UpdateCustomerRequest")
    @ResponsePayload
    public UpdateCustomerResponse update(@RequestPayload UpdateCustomerRequest req) {
        UpdateCustomerResponse res = new UpdateCustomerResponse();
        res.setCustomer(toXml(service.updateCustomer(XmlTypes.uuid(req.getId()),
            new CatalogService.CustomerChanges(req.getFirstName(), req.getLastName(), req.getEmail(), req.getPhone()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "DeleteCustomerRequest")
    @ResponsePayload
    public DeleteCustomerResponse delete(@RequestPayload DeleteCustomerRequest req) {
        service.deleteCustomer(XmlTypes.uuid(req.getId()));
        DeleteCustomerResponse res = new DeleteCustomerResponse();
        res.setDeleted(true);
        return res;
    }

    private static Customer toXml(CustomerEntity e) {
        Customer c = new Customer();
        c.setId(e.getId().toString());
        c.setFirstName(e.getFirstName());
        c.setLastName(e.getLastName());
        c.setEmail(e.getEmail());
        c.setPhone(e.getPhone());
        c.setCreatedAt(XmlTypes.dateTime(e.getCreatedAt()));
        return c;
    }
}
