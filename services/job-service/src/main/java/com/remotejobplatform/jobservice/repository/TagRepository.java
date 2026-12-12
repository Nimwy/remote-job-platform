package com.remotejobplatform.jobservice.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.remotejobplatform.jobservice.entity.Tag;

public interface TagRepository extends JpaRepository<Tag, Long> {

    List<Tag> findAllByActiveTrueOrderByNameAscIdAsc();

    List<Tag> findAllByOrderByNameAscIdAsc();

    Optional<Tag> findBySlug(String slug);

    boolean existsBySlug(String slug);
}
