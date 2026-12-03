package com.remotejobplatform.jobservice.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.remotejobplatform.jobservice.entity.Category;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByActiveTrueOrderBySortOrderAscIdAsc();
}
