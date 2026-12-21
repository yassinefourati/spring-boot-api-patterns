package com.reference.soap.endpoint;

import com.reference.soap.application.CatalogService;
import com.reference.soap.domain.OrderEntity;
import com.reference.soap.domain.OrderState;
import com.reference.soap.orders.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

/** Order service — WSDL at /ws/orders.wsdl. Status changes other than cancel need ADMIN. */
@Endpoint
public class OrderEndpoint {

    static final String NS = "http://reference.com/soap/orders";
    private final CatalogService service;
    private final EndpointSecurity security;

    public OrderEndpoint(CatalogService service, EndpointSecurity security) {
        this.service = service;
        this.security = security;
    }

    @PayloadRoot(namespace = NS, localPart = "GetOrderRequest")
    @ResponsePayload
    public GetOrderResponse get(@RequestPayload GetOrderRequest req) {
        GetOrderResponse res = new GetOrderResponse();
        res.setOrder(toXml(service.order(XmlTypes.uuid(req.getId()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "ListOrdersRequest")
    @ResponsePayload
    public ListOrdersResponse list(@RequestPayload ListOrdersRequest req) {
        var page = service.orders(
            req.getCustomerId() == null ? null : XmlTypes.uuid(req.getCustomerId()),
            req.getStatus() == null ? null : OrderState.valueOf(req.getStatus().value()),
            PageRequest.of(XmlTypes.page(req.getPage()), XmlTypes.size(req.getSize()), Sort.by(Sort.Direction.DESC, "createdAt")));
        ListOrdersResponse res = new ListOrdersResponse();
        page.forEach(o -> res.getOrder().add(toXml(o)));
        res.setTotalCount(page.getTotalElements());
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "CreateOrderRequest")
    @ResponsePayload
    public CreateOrderResponse create(@RequestPayload CreateOrderRequest req) {
        var lines = req.getLine().stream()
            .map(l -> new CatalogService.Line(XmlTypes.uuid(l.getProductId()), l.getQuantity()))
            .toList();
        CreateOrderResponse res = new CreateOrderResponse();
        res.setOrder(toXml(service.createOrder(XmlTypes.uuid(req.getCustomerId()), lines)));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "UpdateOrderStatusRequest")
    @ResponsePayload
    public UpdateOrderStatusResponse updateStatus(@RequestPayload UpdateOrderStatusRequest req) {
        security.requireRole("ADMIN");
        UpdateOrderStatusResponse res = new UpdateOrderStatusResponse();
        res.setOrder(toXml(service.updateStatus(XmlTypes.uuid(req.getId()), OrderState.valueOf(req.getStatus().value()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "CancelOrderRequest")
    @ResponsePayload
    public CancelOrderResponse cancel(@RequestPayload CancelOrderRequest req) {
        CancelOrderResponse res = new CancelOrderResponse();
        res.setOrder(toXml(service.cancel(XmlTypes.uuid(req.getId()))));
        return res;
    }

    private static Order toXml(OrderEntity e) {
        Order o = new Order();
        o.setId(e.getId().toString());
        o.setCustomerId(e.getCustomerId().toString());
        o.setStatus(OrderStatus.fromValue(e.getStatus().name()));
        o.setTotal(e.getTotal());
        o.setCreatedAt(XmlTypes.dateTime(e.getCreatedAt()));
        e.getLines().forEach(l -> {
            OrderLine line = new OrderLine();
            line.setProductId(l.getProductId().toString());
            line.setQuantity(l.getQuantity());
            line.setUnitPrice(l.getUnitPrice());
            o.getLine().add(line);
        });
        return o;
    }
}
