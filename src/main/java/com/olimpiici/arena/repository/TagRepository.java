package com.olimpiici.arena.repository;

import com.olimpiici.arena.domain.Tag;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.*;
import org.springframework.stereotype.Repository;


/**
 * Spring Data  repository for the Tag entity.
 */
@SuppressWarnings("unused")
@Repository
public interface TagRepository extends JpaRepository<Tag, Long> {
	Optional<Tag> findOneByTitle(String title);
	List<Tag> findByVisible(Boolean visible);

	@Query("select t from Tag t where (t.visible is null or t.visible = false) "
		+ "and not exists (select 1 from Problem p, TagCollectionTag tct where p.tags = tct.collection and tct.tag = t) "
		+ "and not exists (select 1 from Submission s, TagCollectionTag tct where s.tags = tct.collection and tct.tag = t) "
		+ "order by t.title asc")
	List<Tag> findUnusedHiddenTags();
}
