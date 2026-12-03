package com.remotejobplatform.jobservice.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.remotejobplatform.jobservice.entity.Tag;

public interface TagRepository extends JpaRepository<Tag, Long> {

    List<Tag> findAllByActiveTrueOrderByNameAscIdAsc();
}
