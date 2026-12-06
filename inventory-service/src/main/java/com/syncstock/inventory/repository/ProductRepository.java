package com.syncstock.inventory.repository;

import com.syncstock.inventory.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductRepository extends JpaRepository<Product, Integer>, JpaSpecificationExecutor<Product> {
    List<Product> findAllByOrderByIdAsc();

    @Query("SELECT DISTINCT p.category FROM Product p WHERE p.category IS NOT NULL AND TRIM(p.category) <> ''")
    List<String> findDistinctCategories();

    @Query("SELECT DISTINCT p.unit FROM Product p WHERE p.unit IS NOT NULL AND TRIM(p.unit) <> ''")
    List<String> findDistinctUnits();
}
