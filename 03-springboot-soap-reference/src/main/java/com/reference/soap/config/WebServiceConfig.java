package com.reference.soap.config;

import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.EnableWs;
import org.springframework.ws.config.annotation.WsConfigurerAdapter;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.soap.server.endpoint.interceptor.PayloadValidatingInterceptor;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;
import org.springframework.xml.xsd.commons.CommonsXsdSchemaCollection;

import java.util.List;

/**
 * Contract-first SOAP setup:
 * - one MessageDispatcherServlet at /ws/*
 * - a WSDL 1.1 generated per XSD: /ws/customers.wsdl, /ws/products.wsdl, /ws/orders.wsdl
 * - every request validated against its XSD before reaching an endpoint (invalid XML → Client fault)
 */
@EnableWs
@Configuration
public class WebServiceConfig extends WsConfigurerAdapter {

    @Bean
    public ServletRegistrationBean<MessageDispatcherServlet> messageDispatcherServlet(ApplicationContext ctx) {
        MessageDispatcherServlet servlet = new MessageDispatcherServlet();
        servlet.setApplicationContext(ctx);
        servlet.setTransformWsdlLocations(true);
        return new ServletRegistrationBean<>(servlet, "/ws/*");
    }

    @Bean public XsdSchema customersSchema() { return new SimpleXsdSchema(new ClassPathResource("wsdl/customers.xsd")); }
    @Bean public XsdSchema productsSchema()  { return new SimpleXsdSchema(new ClassPathResource("wsdl/products.xsd")); }
    @Bean public XsdSchema ordersSchema()    { return new SimpleXsdSchema(new ClassPathResource("wsdl/orders.xsd")); }

    @Bean(name = "customers")
    public DefaultWsdl11Definition customersWsdl(XsdSchema customersSchema) {
        return wsdl("CustomerPort", "http://reference.com/soap/customers", customersSchema);
    }

    @Bean(name = "products")
    public DefaultWsdl11Definition productsWsdl(XsdSchema productsSchema) {
        return wsdl("ProductPort", "http://reference.com/soap/products", productsSchema);
    }

    @Bean(name = "orders")
    public DefaultWsdl11Definition ordersWsdl(XsdSchema ordersSchema) {
        return wsdl("OrderPort", "http://reference.com/soap/orders", ordersSchema);
    }

    private static DefaultWsdl11Definition wsdl(String port, String ns, XsdSchema schema) {
        DefaultWsdl11Definition d = new DefaultWsdl11Definition();
        d.setPortTypeName(port);
        d.setLocationUri("/ws");
        d.setTargetNamespace(ns);
        d.setSchema(schema);
        return d;
    }

    /** A bean, because the schemas are only loaded in afterPropertiesSet(). */
    @Bean
    public CommonsXsdSchemaCollection validationSchemas() {
        CommonsXsdSchemaCollection schemas = new CommonsXsdSchemaCollection(
            new ClassPathResource("wsdl/customers.xsd"),
            new ClassPathResource("wsdl/products.xsd"),
            new ClassPathResource("wsdl/orders.xsd"));
        schemas.setInline(true);
        return schemas;
    }

    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        PayloadValidatingInterceptor validator = new PayloadValidatingInterceptor();
        validator.setXsdSchemaCollection(validationSchemas());
        validator.setValidateRequest(true);
        // Responses are produced from validated data; validate them in tests (see SoapIntegrationTest)
        validator.setValidateResponse(false);
        interceptors.add(validator);
    }
}
