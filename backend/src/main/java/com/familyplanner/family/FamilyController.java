package com.familyplanner.family;

import com.familyplanner.auth.AuthenticatedMember;
import com.familyplanner.auth.AuthDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class FamilyController {

    public record CreateMemberRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotNull Role role,
            @NotNull @Pattern(regexp = AuthDtos.COLOR_PATTERN) String color) {}

    public record UpdateMemberRequest(
            @Size(min = 1, max = 100) @Pattern(regexp = ".*\\S.*") String name,
            @Email @Size(max = 255) String email,
            Role role,
            @Pattern(regexp = AuthDtos.COLOR_PATTERN) String color) {}

    public record ResetPasswordRequest(@NotBlank @Size(min = 8, max = 72) String password) {}

    public record FamilyResponse(java.util.UUID id, String name, List<MemberResponse> members) {}

    private final FamilyRepository families;
    private final MemberRepository members;
    private final PasswordEncoder encoder;

    public FamilyController(FamilyRepository families, MemberRepository members, PasswordEncoder encoder) {
        this.families = families;
        this.members = members;
        this.encoder = encoder;
    }

    @GetMapping("/me")
    public MemberResponse me(@AuthenticationPrincipal AuthenticatedMember me) {
        return members.findByIdAndActiveTrue(me.memberId()).map(MemberResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unknown member"));
    }

    @GetMapping("/family")
    public FamilyResponse family(@AuthenticationPrincipal AuthenticatedMember me) {
        Family family = families.findById(me.familyId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Family not found"));
        List<MemberResponse> list = members.findByFamilyIdAndActiveTrueOrderByName(family.getId()).stream()
                .map(MemberResponse::from).toList();
        return new FamilyResponse(family.getId(), family.getName(), list);
    }

    @PostMapping("/family/members")
    @PreAuthorize("hasRole('PARENT')")
    @ResponseStatus(HttpStatus.CREATED)
    public MemberResponse addMember(@AuthenticationPrincipal AuthenticatedMember me,
                                    @Valid @RequestBody CreateMemberRequest req) {
        if (members.existsByEmailIgnoreCaseAndActiveTrue(req.email())) {
            throw new ApiException(HttpStatus.CONFLICT, "Email is already registered");
        }
        Member member = members.save(new Member(me.familyId(), req.name().trim(), req.email().trim(),
                encoder.encode(req.password()), req.role(), req.color()));
        return MemberResponse.from(member);
    }

    @PatchMapping("/family/members/{id}")
    @Transactional
    public MemberResponse updateMember(@AuthenticationPrincipal AuthenticatedMember me, @PathVariable UUID id,
                                       @Valid @RequestBody UpdateMemberRequest req) {
        Member target = findInFamily(me, id);
        boolean parent = me.role() == Role.PARENT;
        if (!parent) {
            if (!me.memberId().equals(id)) {
                throw new ApiException(HttpStatus.FORBIDDEN, "You can only edit yourself");
            }
            if (req.email() != null || req.role() != null) {
                throw new ApiException(HttpStatus.FORBIDDEN, "Only a parent can change email or role");
            }
        }
        if (req.email() != null && !req.email().equalsIgnoreCase(target.getEmail())
                && members.existsByEmailIgnoreCaseAndActiveTrueAndIdNot(req.email(), id)) {
            throw new ApiException(HttpStatus.CONFLICT, "Email is already registered");
        }
        if (req.role() != null && req.role() != target.getRole()) {
            if (target.getRole() == Role.PARENT) {
                requireAnotherParent(me, "Cannot demote the last parent");
            }
            target.setRole(req.role());
        }
        if (req.name() != null) target.setName(req.name().trim());
        if (req.email() != null) target.setEmail(req.email().trim());
        if (req.color() != null) target.setColor(req.color());
        return MemberResponse.from(members.save(target));
    }

    @PostMapping("/family/members/{id}/password")
    @PreAuthorize("hasRole('PARENT')")
    @Transactional
    public ResponseEntity<Void> resetPassword(@AuthenticationPrincipal AuthenticatedMember me, @PathVariable UUID id,
                                              @Valid @RequestBody ResetPasswordRequest req) {
        findInFamily(me, id).setPasswordHash(encoder.encode(req.password()));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/family/members/{id}")
    @PreAuthorize("hasRole('PARENT')")
    @Transactional
    public ResponseEntity<Void> removeMember(@AuthenticationPrincipal AuthenticatedMember me, @PathVariable UUID id) {
        Member target = findInFamily(me, id);
        if (me.memberId().equals(id)) {
            throw new ApiException(HttpStatus.CONFLICT, "You cannot remove yourself");
        }
        if (target.getRole() == Role.PARENT) {
            requireAnotherParent(me, "Cannot remove the last parent");
        }
        target.deactivate();
        return ResponseEntity.noContent().build();
    }

    private Member findInFamily(AuthenticatedMember me, UUID id) {
        return members.findByIdAndFamilyIdAndActiveTrue(id, me.familyId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Member not found"));
    }

    // Called only when the target is an active parent, so >1 means another parent remains.
    private void requireAnotherParent(AuthenticatedMember me, String message) {
        if (members.countByFamilyIdAndRoleAndActiveTrue(me.familyId(), Role.PARENT) <= 1) {
            throw new ApiException(HttpStatus.CONFLICT, message);
        }
    }
}
