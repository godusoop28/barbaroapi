package com.barbaro.api.suppliers;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SupplierProductRepository extends JpaRepository<SupplierProduct, SupplierProduct.Key> {
    List<SupplierProduct> findByProductId(Long productId);

    List<SupplierProduct> findBySupplierId(Long supplierId);

    void deleteByProductId(Long productId);
}
