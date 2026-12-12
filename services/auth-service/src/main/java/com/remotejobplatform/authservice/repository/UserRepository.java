package com.remotejobplatform.authservice.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.remotejobplatform.authservice.entity.User;

public interface UserRepository extends JpaRepository<User, Long> {

    boolean existsByEmail(String email);

    Optional<User> findByEmail(String email);

    Optional<User> findByGoogleId(String googleId);

    @EntityGraph(attributePaths = "contacts")
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdWithContacts(@Param("id") Long id);

    @Query("""
            select u from User u
            where u.role = :role
              and (lower(u.name) like lower(concat('%', coalesce(:search, ''), '%'))
                   or lower(u.email) like lower(concat('%', coalesce(:search, ''), '%')))
              and (:status is null or u.status = :status)
            """)
    Page<User> searchUsers(@Param("role") User.Role role,
                           @Param("search") String search,
                           @Param("status") User.Status status,
                           Pageable pageable);
}
