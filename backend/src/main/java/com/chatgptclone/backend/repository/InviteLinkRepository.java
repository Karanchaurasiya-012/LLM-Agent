package com.chatgptclone.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.chatgptclone.backend.model.InviteLink;

public interface InviteLinkRepository extends MongoRepository<InviteLink, String> {

	Optional<InviteLink> findByToken(String token);

	List<InviteLink> findByOwnerAdminIdOrderByCreatedAtDesc(String ownerAdminId);

	Optional<InviteLink> findFirstByOwnerAdminIdAndEnabledTrueOrderByCreatedAtDesc(String ownerAdminId);
}
