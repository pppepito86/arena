package com.olimpiici.arena.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import com.olimpiici.arena.domain.Tag;
import com.olimpiici.arena.repository.ProblemRepository;
import com.olimpiici.arena.repository.SubmissionRepository;
import com.olimpiici.arena.repository.TagCollectionRepository;
import com.olimpiici.arena.repository.TagCollectionTagRepository;
import com.olimpiici.arena.repository.TagRepository;
import com.olimpiici.arena.service.dto.TagDTO;
import com.olimpiici.arena.service.mapper.ProblemMapper;
import com.olimpiici.arena.service.mapper.SubmissionMapper;
import com.olimpiici.arena.service.mapper.TagMapper;
import com.olimpiici.arena.web.rest.errors.BadRequestAlertException;

public class TagServiceTest {

    @Mock
    private TagRepository tagRepository;

    @Mock
    private TagCollectionTagRepository tagCollectionTagRepository;

    @Mock
    private TagCollectionRepository tagCollectionRepository;

    @Mock
    private ProblemRepository problemRepository;

    @Mock
    private TagMapper tagMapper;

    @Mock
    private ProblemMapper problemMapper;

    @Mock
    private SubmissionRepository submissionRepository;

    @Mock
    private SubmissionMapper submissionMapper;

    private TagService tagService;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        tagService = new TagService(
            tagRepository,
            tagCollectionTagRepository,
            tagCollectionRepository,
            problemRepository,
            tagMapper,
            problemMapper,
            submissionRepository,
            submissionMapper
        );
    }

    @Test
    public void testFindOrCreateNewForcesHiddenAndStripsKeywords() {
        TagDTO dto = new TagDTO();
        dto.setTitle("  My Custom Tag  ");
        dto.setVisible(true);
        dto.setKeywords("spam,keywords");

        when(tagRepository.findOneByTitle("My Custom Tag")).thenReturn(Optional.empty());
        when(tagRepository.save(any(Tag.class))).thenAnswer(inv -> inv.getArgument(0));

        Tag created = tagService.findOrCreateNew(dto);

        ArgumentCaptor<Tag> captor = ArgumentCaptor.forClass(Tag.class);
        verify(tagRepository).save(captor.capture());
        assertThat(created.getTitle()).isEqualTo("My Custom Tag");
        assertThat(created.isVisible()).isFalse();
        assertThat(created.getKeywords()).isNull();
        assertThat(captor.getValue().isVisible()).isFalse();
    }

    @Test
    public void testFindOrCreateNewRejectsNullDto() {
        assertThatThrownBy(() -> tagService.findOrCreateNew(null))
            .isInstanceOf(BadRequestAlertException.class);
    }

    @Test
    public void testFindOrCreateNewRejectsBlankTitle() {
        TagDTO dto = new TagDTO();
        dto.setTitle("   ");

        assertThatThrownBy(() -> tagService.findOrCreateNew(dto))
            .isInstanceOf(BadRequestAlertException.class);
    }

    @Test
    public void testFindOrCreateNewRejectsUnknownId() {
        TagDTO dto = new TagDTO();
        dto.setId(999L);
        when(tagRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tagService.findOrCreateNew(dto))
            .isInstanceOf(BadRequestAlertException.class);
    }
}
