package com.syncstock.inventory.repository;

import com.syncstock.inventory.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductRepository extends JpaRepository<Product, Integer>, JpaSpecificationExecutor<Product> {
    boolean existsBySku(String sku);

    List<Product> findAllByOrderByIdAsc();
    Page<Product> findAllByOrderByIdAsc(Pageable pageable);
}
