package com.rbdip.bookstore.order;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

    private final OrderValidator validator;
    private final OrderPersistence persistence;
    private final PricingCalculator pricingCalculator;
    private final OrderConfirmation confirmation;

    public OrderService(OrderValidator validator, OrderPersistence persistence,
                        PricingCalculator pricingCalculator, OrderConfirmation confirmation) {
        this.validator = validator;
        this.persistence = persistence;
        this.pricingCalculator = pricingCalculator;
        this.confirmation = confirmation;
    }

    @Transactional
    public Order createOrder(CreateOrderRequest request) {
        List<OrderValidator.ValidatedItem> items = validator.validate(request);
        List<PricingCalculator.LineItem> lineItems = items.stream()
                .map(item -> new PricingCalculator.LineItem(item.product().getPrice(), item.quantity()))
                .toList();
        BigDecimal total = pricingCalculator.calculateOrderTotal(lineItems, request.customerType(), request.couponCode());
        Order order = persistence.save(request, items);
        confirmation.send(request.customerFullName(), order.getId(), total);
        return order;
    }
}
