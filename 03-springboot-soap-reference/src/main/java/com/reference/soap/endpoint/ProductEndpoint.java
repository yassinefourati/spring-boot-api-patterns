package com.reference.soap.endpoint;

import com.reference.soap.application.CatalogService;
import com.reference.soap.domain.ProductEntity;
import com.reference.soap.products.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

/** Product service — WSDL at /ws/products.wsdl. Write operations need the ADMIN role. */
@Endpoint
public class ProductEndpoint {

    static final String NS = "http://reference.com/soap/products";
    private final CatalogService service;
    private final EndpointSecurity security;

    public ProductEndpoint(CatalogService service, EndpointSecurity security) {
        this.service = service;
        this.security = security;
    }

    @PayloadRoot(namespace = NS, localPart = "GetProductRequest")
    @ResponsePayload
    public GetProductResponse get(@RequestPayload GetProductRequest req) {
        GetProductResponse res = new GetProductResponse();
        res.setProduct(toXml(service.product(XmlTypes.uuid(req.getId()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "ListProductsRequest")
    @ResponsePayload
    public ListProductsResponse list(@RequestPayload ListProductsRequest req) {
        var page = service.products(Boolean.TRUE.equals(req.isInStockOnly()),
            PageRequest.of(XmlTypes.page(req.getPage()), XmlTypes.size(req.getSize()), Sort.by("name")));
        ListProductsResponse res = new ListProductsResponse();
        page.forEach(p -> res.getProduct().add(toXml(p)));
        res.setTotalCount(page.getTotalElements());
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "CreateProductRequest")
    @ResponsePayload
    public CreateProductResponse create(@RequestPayload CreateProductRequest req) {
        security.requireRole("ADMIN");
        CreateProductResponse res = new CreateProductResponse();
        res.setProduct(toXml(service.createProduct(
            new CatalogService.NewProduct(req.getName(), req.getDescription(), req.getPrice(), req.getStock()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "UpdateProductRequest")
    @ResponsePayload
    public UpdateProductResponse update(@RequestPayload UpdateProductRequest req) {
        security.requireRole("ADMIN");
        UpdateProductResponse res = new UpdateProductResponse();
        res.setProduct(toXml(service.updateProduct(XmlTypes.uuid(req.getId()),
            new CatalogService.ProductChanges(req.getName(), req.getDescription(), req.getPrice()))));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "AdjustStockRequest")
    @ResponsePayload
    public AdjustStockResponse adjustStock(@RequestPayload AdjustStockRequest req) {
        security.requireRole("ADMIN");
        AdjustStockResponse res = new AdjustStockResponse();
        res.setProduct(toXml(service.adjustStock(XmlTypes.uuid(req.getId()), req.getDelta())));
        return res;
    }

    @PayloadRoot(namespace = NS, localPart = "DeleteProductRequest")
    @ResponsePayload
    public DeleteProductResponse delete(@RequestPayload DeleteProductRequest req) {
        security.requireRole("ADMIN");
        service.deleteProduct(XmlTypes.uuid(req.getId()));
        DeleteProductResponse res = new DeleteProductResponse();
        res.setDeleted(true);
        return res;
    }

    private static Product toXml(ProductEntity e) {
        Product p = new Product();
        p.setId(e.getId().toString());
        p.setName(e.getName());
        p.setDescription(e.getDescription());
        p.setPrice(e.getPrice().setScale(2, java.math.RoundingMode.HALF_UP));
        p.setStock(e.getStock());
        p.setCreatedAt(XmlTypes.dateTime(e.getCreatedAt()));
        return p;
    }
}
