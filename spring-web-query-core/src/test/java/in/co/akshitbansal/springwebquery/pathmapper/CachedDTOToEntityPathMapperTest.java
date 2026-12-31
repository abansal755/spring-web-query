/*
 * Copyright 2026-present Akshit Bansal
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package in.co.akshitbansal.springwebquery.pathmapper;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.common.util.concurrent.Striped;
import in.co.akshitbansal.springwebquery.common.entity.UserEntity;
import in.co.akshitbansal.springwebquery.common.model.User;
import in.co.akshitbansal.springwebquery.exception.QueryConfigurationException;
import in.co.akshitbansal.springwebquery.exception.QueryFieldValidationException;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.Lock;

import static in.co.akshitbansal.springwebquery.pathmapper.CachedDTOToEntityPathMapper.CacheKey;
import static in.co.akshitbansal.springwebquery.pathmapper.DTOToEntityPathMapper.MappingResult;
import static org.junit.jupiter.api.Assertions.*;

class CachedDTOToEntityPathMapperTest {

	@Test
	void testConstructionWithNullEntityClass() {
		var successfulResolutions = new ConcurrentHashMap<CacheKey, MappingResult>();
		var failedResolutions = newFailedResolutions();
		var stripedLock = newStripedLock();
		assertThrows(NullPointerException.class, () -> new CachedDTOToEntityPathMapper(
				null, User.class, successfulResolutions, failedResolutions, stripedLock
		));
	}

	@Test
	void testConstructionWithNullDTOClass() {
		var successfulResolutions = new ConcurrentHashMap<CacheKey, MappingResult>();
		var failedResolutions = newFailedResolutions();
		var stripedLock = newStripedLock();
		assertThrows(NullPointerException.class, () -> new CachedDTOToEntityPathMapper(
				UserEntity.class, null, successfulResolutions, failedResolutions, stripedLock
		));
	}

	@Test
	void testConstructionWithNullSuccessfulResolutions() {
		var failedResolutions = newFailedResolutions();
		var stripedLock = newStripedLock();
		assertThrows(NullPointerException.class, () -> new CachedDTOToEntityPathMapper(
				UserEntity.class, User.class, null, failedResolutions, stripedLock
		));
	}

	@Test
	void testConstructionWithNullFailedResolutions() {
		var successfulResolutions = new ConcurrentHashMap<CacheKey, MappingResult>();
		var stripedLock = newStripedLock();
		assertThrows(NullPointerException.class, () -> new CachedDTOToEntityPathMapper(
				UserEntity.class, User.class, successfulResolutions, null, stripedLock
		));
	}

	@Test
	void testConstructionWithNullStripedLock() {
		var successfulResolutions = new ConcurrentHashMap<CacheKey, MappingResult>();
		var failedResolutions = newFailedResolutions();
		assertThrows(NullPointerException.class, () -> new CachedDTOToEntityPathMapper(
				UserEntity.class, User.class, successfulResolutions, failedResolutions, null
		));
	}

	@Test
	void testShouldReturnSameInstanceForRepeatedSuccessfulLookup() {
		// Constructing the mapper
		ConcurrentMap<CacheKey, MappingResult> successfulResolutions = new ConcurrentHashMap<>();
		Cache<CacheKey, RuntimeException> failedResolutions = newFailedResolutions();
		Striped<Lock> stripedLock = newStripedLock();
		CachedDTOToEntityPathMapper mapper = new CachedDTOToEntityPathMapper(
				UserEntity.class, User.class,
				successfulResolutions, failedResolutions, stripedLock
		);

		// Asserting that the cache is empty
		assertEquals(0, successfulResolutions.size());

		// Loading mapper's cache with one result
		MappingResult result = mapper.map("email");
		// Asserting that the cache has one entry
		assertEquals(1, successfulResolutions.size());
		// Assertion on entity path
		assertEquals("email", result.getPath());
		// Assertions on terminal DTO field
		Field field = result.getTerminalDTOField();
		assertEquals("email", field.getName());
		assertEquals(User.class, field.getDeclaringClass());

		// Calling the mapper again with the same path
		MappingResult result2 = mapper.map("email");
		// Asserting that the cache has one entry
		assertEquals(1, successfulResolutions.size());
		// The result objects should be the same (== not just equals)
		assertSame(result, result2);
	}

	@Test
	void cachedFieldFailurePreservesTheOriginalCauseAndFieldPath() {
		var failures = newFailedResolutions();
		var mapper = new CachedDTOToEntityPathMapper(
				UserEntity.class, User.class, new ConcurrentHashMap<>(), failures, newStripedLock()
		);

		var original = assertThrows(QueryFieldValidationException.class, () -> mapper.map("hello"));
		var hit = assertThrows(QueryFieldValidationException.class, () -> mapper.map("hello"));
		var nextHit = assertThrows(QueryFieldValidationException.class, () -> mapper.map("hello"));

		assertNotSame(original, hit);
		assertNotSame(hit, nextHit);
		assertSame(original, hit.getCause());
		assertSame(original, nextHit.getCause());
		assertEquals(original.getMessage(), hit.getMessage());
		assertEquals("hello", hit.getFieldPath());
		assertEquals(1, failures.estimatedSize());
	}

	@Test
	void cachedInvalidEntityPathRemainsAConfigurationError() {
		var mapper = new CachedDTOToEntityPathMapper(
				UserEntity.class, User.class, new ConcurrentHashMap<>(), newFailedResolutions(), newStripedLock()
		);

		var original = assertThrows(QueryConfigurationException.class, () -> mapper.map("addresses.city"));
		var hit = assertThrows(QueryConfigurationException.class, () -> mapper.map("addresses.city"));

		assertSame(original, hit.getCause());
		assertEquals(original.getMessage(), hit.getMessage());
	}

	@Test
	void cachedUnexpectedFailureKeepsItsCause() {
		var failures = newFailedResolutions();
		var original = new IllegalStateException("unexpected failure");
		failures.put(CacheKey.of(UserEntity.class, User.class, "hello"), original);
		var mapper = new CachedDTOToEntityPathMapper(
				UserEntity.class, User.class, new ConcurrentHashMap<>(), failures, newStripedLock()
		);

		var hit = assertThrowsExactly(RuntimeException.class, () -> mapper.map("hello"));

		assertSame(original, hit.getCause());
		assertEquals(original.getMessage(), hit.getMessage());
	}

	private Cache<CacheKey, RuntimeException> newFailedResolutions() {
		return Caffeine
				.newBuilder()
				.maximumSize(10)
				.build();
	}

	private Striped<Lock> newStripedLock() {
		return Striped.lock(2);
	}
}
