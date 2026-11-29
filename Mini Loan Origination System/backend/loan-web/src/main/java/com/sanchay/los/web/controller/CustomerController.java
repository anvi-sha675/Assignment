package com.sanchay.los.web.controller;

import com.sanchay.los.model.Customer;
import com.sanchay.los.model.input.CustomerInput;
import com.sanchay.los.service.BusinessClock;
import com.sanchay.los.service.CustomerService;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.web.dto.Requests;
import com.sanchay.los.web.dto.Views;
import com.sanchay.los.web.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/customers")
@Tag(name = "Customers")
public class CustomerController {
    private final CustomerService customers;
    private final DisbursementService disbursements;
    private final BusinessClock clock;
    private final CurrentUser currentUser;

    public CustomerController(CustomerService customers, DisbursementService disbursements, BusinessClock clock,
                              CurrentUser currentUser) {
        this.customers = customers;
        this.disbursements = disbursements;
        this.clock = clock;
        this.currentUser = currentUser;
    }

    @GetMapping
    public Views.PageView<Views.CustomerListItem> list(@RequestParam(required = false) String q,
                                                       @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "20") int size) {
        var result = customers.search(q, page, size);
        var today = clock.today();
        return new Views.PageView<>(result.items().stream().map(s -> Views.CustomerListItem.of(s, today)).toList(),
                result.total(), result.page(), result.size(), result.totalPages());
    }

    @GetMapping("/search")
    public Views.PageView<Views.CustomerListItem> search(@RequestParam String q) {
        return list(q, 0, 10);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('LOAN_OFFICER')")
    public Views.CustomerDetail create(@Valid @RequestBody Requests.CustomerRequest body, HttpServletRequest request) {
        var ctx = currentUser.context(request);
        Customer c = customers.create(toInput(body), ctx);
        return Views.CustomerDetail.of(c, clock.today(), ctx);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable long id, HttpServletRequest request) {
        var ctx = currentUser.context(request);
        Customer c = customers.get(id);
        var apps = customers.applicationsOf(id);
        BigDecimal disbursed = BigDecimal.ZERO;
        for (var a : apps) {
            if (a.getStatus().isDisbursedOrLater()) {
                disbursed = disbursed.add(disbursements.findByApplication(a.getApplicationId())
                        .map(d -> d.amount()).orElse(BigDecimal.ZERO));
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customer", Views.CustomerDetail.of(c, clock.today(), ctx));
        m.put("applications", apps.stream().map(Views.ApplicationListItem::of).toList());
        m.put("disbursedTotal", disbursed);
        m.put("activeApplications", apps.stream().filter(a -> a.getStatus().isActive()).count());
        return m;
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('LOAN_OFFICER')")
    public Views.CustomerDetail update(@PathVariable long id, @Valid @RequestBody Requests.CustomerRequest body,
                                       HttpServletRequest request) {
        var ctx = currentUser.context(request);
        Customer c = customers.update(id, toInput(body), body.version() == null ? -1 : body.version(), ctx);
        return Views.CustomerDetail.of(c, clock.today(), ctx);
    }

    /** Reveals full PAN and Aadhaar. Restricted and audited. */
    @PostMapping("/{id}/kyc-reveal")
    @PreAuthorize("hasAnyRole('CREDIT_OFFICER','AUDITOR')")
    public CustomerService.KycReveal revealKyc(@PathVariable long id, HttpServletRequest request) {
        return customers.revealKyc(id, currentUser.context(request));
    }

    @GetMapping("/{id}/applications")
    public List<Views.ApplicationListItem> applications(@PathVariable long id) {
        return customers.applicationsOf(id).stream().map(Views.ApplicationListItem::of).toList();
    }

    private static CustomerInput toInput(Requests.CustomerRequest b) {
        return new CustomerInput(b.fullName(), b.dateOfBirth(), b.mobile(), b.email(), b.addressLine1(), b.addressLine2(),
                b.city(), b.state(), b.pinCode(), b.pan(), b.aadhaar());
    }
}
