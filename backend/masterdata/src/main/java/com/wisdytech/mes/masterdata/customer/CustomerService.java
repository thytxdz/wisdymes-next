package com.wisdytech.mes.masterdata.customer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wisdytech.mes.masterdata.customer.CustomerDtos.CreateCustomer;
import com.wisdytech.mes.masterdata.customer.CustomerDtos.CustomerSearch;
import com.wisdytech.mes.masterdata.customer.CustomerDtos.CustomerView;
import com.wisdytech.mes.masterdata.customer.CustomerDtos.UpdateCustomer;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 客户的业务规则：照物料样板写（编码重复检查、乐观锁、软删除、数据状态、启用前必填、审计日志）。
 * 名称是"启用前必填"；国家 / 地区统一存大写的两位字母代码。
 */
@Service
class CustomerService {

    static final String ENTITY = "masterdata.customer";

    private final CustomerMapper mapper;
    private final AuditLog audit;

    CustomerService(CustomerMapper mapper, AuditLog audit) {
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    PageResult<CustomerView> search(CustomerSearch search) {
        Page<Customer> page = mapper.selectPage(Page.of(search.page(), search.size()),
                where(search).orderByAsc(Customer::getCode));
        return PageResult.of(page, CustomerView::of);
    }

    @Transactional(readOnly = true)
    CustomerView get(long id) {
        return CustomerView.of(load(id));
    }

    @Transactional
    CustomerView create(CreateCustomer r) {
        if (existsByCode(r.code())) {
            throw BusinessException.conflict("masterdata.customer.codeDuplicated", r.code());
        }
        Customer x = new Customer();
        x.setCode(r.code());
        x.setStatus(DataStatus.initial(r.activate()));
        x.setName(text(r.name()));
        x.setShortName(text(r.shortName()));
        x.setCountry(country(r.country()));
        x.setAddress(text(r.address()));
        x.setContactName(text(r.contactName()));
        x.setContactPhone(text(r.contactPhone()));
        x.setContactEmail(text(r.contactEmail()));
        x.setRemark(text(r.remark()));
        x.setExt(r.ext() == null ? Map.of() : r.ext());
        completeness(x).requireIfNotDraft(x.getStatus());
        try {
            mapper.insert(x);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.customer.codeDuplicated", r.code());
        }
        CustomerView created = CustomerView.of(mapper.selectById(x.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    CustomerView update(long id, UpdateCustomer r) {
        Customer x = load(id);
        if (!x.getVersion().equals(r.version())) {
            throw BusinessException.staleVersion();
        }
        CustomerView before = CustomerView.of(x);
        if (!x.getCode().equals(r.code())) {
            x.getStatus().checkCodeChangeable();
            if (existsByCode(r.code())) {
                throw BusinessException.conflict("masterdata.customer.codeDuplicated", r.code());
            }
            x.setCode(r.code());
        }
        x.setName(text(r.name()));
        x.setShortName(text(r.shortName()));
        x.setCountry(country(r.country()));
        x.setAddress(text(r.address()));
        x.setContactName(text(r.contactName()));
        x.setContactPhone(text(r.contactPhone()));
        x.setContactEmail(text(r.contactEmail()));
        x.setRemark(text(r.remark()));
        x.setExt(r.ext() == null ? Map.of() : r.ext());
        completeness(x).requireIfNotDraft(x.getStatus());
        try {
            if (mapper.updateById(x) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.customer.codeDuplicated", r.code());
        }
        CustomerView after = CustomerView.of(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Customer x = load(id);
        x.getStatus().checkDeletable();
        mapper.deleteById(x);
        audit.record(ENTITY, id, AuditLog.DELETE, x.getCode(), Map.of("before", CustomerView.of(x)));
    }

    /** 批量启用：有一条没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Customer> targets = ids.stream().distinct().map(this::load).toList();
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(x -> batch.add(x.getCode(), completeness(x)));
        batch.orThrow();
        for (Customer x : targets) {
            if (x.getStatus() != DataStatus.ACTIVE) {
                changeStatus(x, DataStatus.ACTIVE);
            }
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Customer x = load(id);
            if (x.getStatus() != DataStatus.INACTIVE) {
                changeStatus(x, x.getStatus().deactivate());
            }
        }
    }

    /** 启用前必填：名称。 */
    static Completeness completeness(Customer x) {
        return Completeness.check().require("name", "masterdata.customer.field.name", x.getName());
    }

    private void changeStatus(Customer x, DataStatus next) {
        DataStatus before = x.getStatus();
        x.setStatus(next);
        if (mapper.updateById(x) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, x.getId(), AuditLog.UPDATE, x.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private LambdaQueryWrapper<Customer> where(CustomerSearch search) {
        String keyword = StringUtils.hasText(search.keyword()) ? search.keyword().strip() : null;
        return Wrappers.<Customer>lambdaQuery()
                .and(keyword != null, w -> w.like(Customer::getCode, keyword).or().like(Customer::getName, keyword)
                        .or().like(Customer::getShortName, keyword))
                .eq(search.status() != null, Customer::getStatus, search.status());
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<Customer>lambdaQuery().eq(Customer::getCode, code));
    }

    private Customer load(long id) {
        Customer x = mapper.selectById(id);
        if (x == null) {
            throw BusinessException.notFound("masterdata.customer.notFound", id);
        }
        return x;
    }

    private static String country(String value) {
        return StringUtils.hasText(value) ? value.strip().toUpperCase(Locale.ROOT) : null;
    }

    private static String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
