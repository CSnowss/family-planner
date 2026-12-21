package com.familyplanner.family;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, UUID> {

    Optional<Member> findByEmailIgnoreCaseAndActiveTrue(String email);

    boolean existsByEmailIgnoreCaseAndActiveTrue(String email);

    boolean existsByEmailIgnoreCaseAndActiveTrueAndIdNot(String email, UUID id);

    Optional<Member> findByIdAndActiveTrue(UUID id);

    Optional<Member> findByIdAndFamilyIdAndActiveTrue(UUID id, UUID familyId);

    List<Member> findByFamilyIdAndActiveTrueOrderByName(UUID familyId);

    long countByFamilyIdAndRoleAndActiveTrue(UUID familyId, Role role);
}
