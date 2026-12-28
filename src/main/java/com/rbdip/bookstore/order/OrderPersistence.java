package com.rbdip.bookstore.order;

import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class OrderPersistence {

    private final OrderRepository orderRepository;
    private final CustomerRepository customerRepository;

    public OrderPersistence(OrderRepository orderRepository, CustomerRepository customerRepository) {
        this.orderRepository = orderRepository;
        this.customerRepository = customerRepository;
    }

    public Order save(CreateOrderRequest request, List<OrderValidator.ValidatedItem> items) {
        Customer customer = customerRepository.findOrCreate(
                request.customerFullName(), request.customerAddress(), request.customerPhone());
        Order order = new Order(customer, "new");
        for (OrderValidator.ValidatedItem item : items) {
            order.addItem(item.product(), item.quantity());
        }
        return orderRepository.save(order);
    }
}
