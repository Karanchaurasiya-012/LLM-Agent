package com.chatgptclone.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import com.chatgptclone.backend.model.UsageDaily;

public interface UsageDailyRepository extends MongoRepository<UsageDaily, String> {

	Optional<UsageDaily> findByOwnerAdminIdAndUserIdAndDay(
			String ownerAdminId,
			String userId,
			String day
	);

	@Query("{ 'ownerAdminId': ?0, 'day': { $gte: ?1, $lte: ?2 } }")
	List<UsageDaily> findByOwnerAdminIdAndDayBetweenOrderByDayAsc(
			String ownerAdminId,
			String fromDay,
			String toDay
	);

	List<UsageDaily> findByOwnerAdminIdAndUserIdAndDayBetweenOrderByDayAsc(
			String ownerAdminId,
			String userId,
			String fromDay,
			String toDay
	);
}
