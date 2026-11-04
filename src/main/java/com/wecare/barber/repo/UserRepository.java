package com.wecare.barber.repo;

import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByUsernameIgnoreCase(String username);

    Optional<User> findByPhone(String phone);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByPhone(String phone);

    List<User> findByRole(Role role);

    boolean existsByIdAndDeletedAtIsNull(Long id);

    /** A token only works while the account exists and isn't banned. */
    boolean existsByIdAndDeletedAtIsNullAndBannedAtIsNull(Long id);

    List<User> findByRoleIn(Collection<Role> roles);

    /** Moderator account search: matches email, username, name or phone; newest first; deleted accounts left out. */
    @Query("""
            select u from User u where u.deletedAt is null and (:q = ''
              or lower(u.email) like concat('%', :q, '%') or lower(u.username) like concat('%', :q, '%')
              or lower(u.fullName) like concat('%', :q, '%') or u.phone like concat('%', :q, '%'))
            order by u.createdAt desc""")
    List<User> search(@Param("q") String q, Pageable page);

    List<User> findByBannedAtIsNotNullAndDeletedAtIsNullOrderByBannedAtDesc();
}
