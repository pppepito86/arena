package com.olimpiici.arena.service.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;

import org.junit.Test;

import com.olimpiici.arena.service.dto.InfosAnnouncementDTO;
import com.olimpiici.arena.service.dto.InfosAnnouncementDTO.Group;
import com.olimpiici.arena.service.dto.InfosAnnouncementDTO.Problem;

public class InfosHtmlParserTest {

    private static final String BASE_URL = "https://infos.infosbg.com";

    @Test
    public void testParseHomePage_InlineMaterialsLinkedMaterialsAndNonMaterialFiltered() {
        String html = "<html><body>"
            + "<article><div class='card'><div class='card-body'>"
            + "  <h5 class='card-title'>Национален есенен турнир 2026</h5>"
            + "  <span class='card-text'>"
            + "    <span class='materials'>"
            + "      <p><strong>Група A (11-12 клас)</strong></p>"
            + "      <ul>"
            + "        <li>Тестове и авторски решения: "
            + "            <a href='/files/Contests/ETI/2026/A/problems/bitmax.zip'>bitmax</a>, "
            + "            <a href='http://infos.infosbg.com/files/Contests/ETI/2026/A/problems/dice.zip'>dice</a></li>"
            + "        <li><a href='//evil.example.com/files/Contests/ETI/2026/A/problems/evil.zip'>evil</a></li>"
            + "        <li><a href='/files/Contests/ETI/2026/A/submissions_A.zip'>Решения</a></li>"
            + "      </ul>"
            + "      <p><strong>Група B (9-10 клас)</strong></p>"
            + "      <ul>"
            + "        <li>Тестове: <a href='/files/Contests/ETI/2026/B/problems/game.zip'>game</a></li>"
            + "      </ul>"
            + "    </span>"
            + "    <span class='information'><p>Обявление</p></span>"
            + "  </span>"
            + "</div></div></article>"
            + "<article><div class='card'><div class='card-body'>"
            + "  <h5 class='card-title'>НОИ 2026</h5>"
            + "  <span class='card-text'>"
            + "    <span><b>Материали:</b> <a href='/contests/NOI/2026'>тук</a></span>"
            + "    <span class='information'><p>Подробности</p></span>"
            + "  </span>"
            + "</div></div></article>"
            + "<article><div class='card'><div class='card-body'>"
            + "  <h5 class='card-title'>Регистрация за ЗМС</h5>"
            + "  <span class='card-text'><span class='information'><p>Без материали</p></span></span>"
            + "</div></div></article>"
            + "</body></html>";

        List<InfosAnnouncementDTO> announcements = InfosHtmlParser.parseHomePage(html, BASE_URL);

        assertThat(announcements).hasSize(2);

        InfosAnnouncementDTO eti = announcements.get(0);
        assertThat(eti.title).isEqualTo("Национален есенен турнир 2026");
        assertThat(eti.year).isEqualTo("2026");
        assertThat(eti.materialsUrl).isNull();
        assertThat(eti.groups).extracting(g -> g.label).containsExactly("A", "B");

        List<Problem> groupA = eti.groups.get(0).problems;
        assertThat(groupA).hasSize(2);
        assertThat(groupA.get(0).title).isEqualTo("bitmax");
        assertThat(groupA.get(0).zipUrl).isEqualTo("https://infos.infosbg.com/files/Contests/ETI/2026/A/problems/bitmax.zip");
        // Hardcoded http:// on infos.infosbg.com upgraded to https://; protocol-relative foreign host ignored
        assertThat(groupA.get(1).zipUrl).isEqualTo("https://infos.infosbg.com/files/Contests/ETI/2026/A/problems/dice.zip");

        InfosAnnouncementDTO noi = announcements.get(1);
        assertThat(noi.title).isEqualTo("НОИ 2026");
        assertThat(noi.year).isEqualTo("2026");
        assertThat(noi.materialsUrl).isEqualTo("https://infos.infosbg.com/contests/NOI/2026");
        assertThat(noi.groups).isEmpty();
    }

    @Test
    public void testParseContestPage_MergesMultiDayProblemsAndMatchesPreferredTitleBeforeFilteringEmpty() {
        String html = "<html><body>"
            + "<article><div class='card'><div class='card-body'>"
            + "  <h5 class='card-title'>Национален кръг на НОИ 2026</h5>"
            + "  <span class='card-text'><span class='materials'><p>Само класиране засега</p></span></span>"
            + "</div></div></article>"
            + "<article><div class='card'><div class='card-body'>"
            + "  <h5 class='card-title'>Областен кръг на НОИ 2026</h5>"
            + "  <span class='card-text'><span class='materials'><ul>"
            + "    <li><a href='/files/Contests/NOI-3/2026/day1/AB/problems/madcows.zip'>madcows</a></li>"
            + "    <li><a href='/files/Contests/NOI-3/2026/day1/AB/problems/primes.zip'>primes</a></li>"
            + "    <li><a href='/files/Contests/NOI-3/2026/day1/AB/submissions_AB1.zip'>Решения</a></li>"
            + "    <li><a href='/files/Contests/NOI-3/2026/day2/AB/problems/abstract.zip'>abstract</a></li>"
            + "    <li><a href='/files/Contests/NOI-3/2026/day2/AB/problems/fortuna.zip'>fortuna</a></li>"
            + "  </ul></span></span>"
            + "</div></div></article>"
            + "</body></html>";

        // Matching a round that has NO ZIPs yet must return empty (not silently return another round!)
        assertThat(InfosHtmlParser.parseContestPage(html, BASE_URL, "Национален кръг на НОИ 2026")).isEmpty();

        // Without preferredTitle: returns the round with problems, merging Day 1 + Day 2 into one AB group
        List<InfosAnnouncementDTO> allRounds = InfosHtmlParser.parseContestPage(html, BASE_URL, null);
        assertThat(allRounds).hasSize(1);
        InfosAnnouncementDTO round = allRounds.get(0);
        assertThat(round.year).isEqualTo("2026");
        assertThat(round.groups).hasSize(1);
        Group groupAB = round.groups.get(0);
        assertThat(groupAB.label).isEqualTo("AB");
        assertThat(groupAB.problems).extracting(p -> p.title)
            .containsExactly("madcows", "primes", "abstract", "fortuna");
    }

    @Test
    public void testParseProblemZipPath_SchoolsAndSingleGroupLayouts() {
        InfosHtmlParser.ParsedProblemPath school =
            InfosHtmlParser.parseProblemZipPath("/files/Schools/2026/NSI/A/problems/graph.zip");
        assertThat(school).isNotNull();
        assertThat(school.groupLabel).isEqualTo("A");
        assertThat(school.year).isEqualTo("2026");
        assertThat(school.stem).isEqualTo("graph");

        InfosHtmlParser.ParsedProblemPath singleGroup =
            InfosHtmlParser.parseProblemZipPath("/files/Contests/IOI/2026/day2/problems/aliens.zip");
        assertThat(singleGroup).isNotNull();
        assertThat(singleGroup.groupLabel).isEmpty();
        assertThat(singleGroup.year).isEqualTo("2026");
        assertThat(singleGroup.stem).isEqualTo("aliens");

        assertThat(InfosHtmlParser.parseProblemZipPath("/files/Contests/ETI/2026/A/submissions_A.zip")).isNull();
    }

    @Test
    public void testResolveSafeUri_IdempotentEncodingForSpacesCyrillicPlusAndRejectsEncodedTraversal() {
        URI base = URI.create(BASE_URL);
        // Unencoded space, brackets, '+', and Cyrillic encode cleanly to ASCII once
        URI first = InfosHtmlParser.resolveSafeUri(
            "/files/Contests/ETI/2026/A/problems/задача 1+2 [v1].zip", base, true);
        assertThat(first).isNotNull();
        assertThat(first.toString()).doesNotContain("%25");
        assertThat(first.toString()).contains("%20").contains("+").contains("%5Bv1%5D").contains("%D0%B7");
        assertThat(first.getPath()).isEqualTo("/files/Contests/ETI/2026/A/problems/задача 1+2 [v1].zip");

        // Second pass (e.g. parseContestPage -> validateInfosZipUrl) must be identical, not double-encoded
        URI second = InfosHtmlParser.resolveSafeUri(first.toString(), base, true);
        assertThat(second).isEqualTo(first);

        // Encoded traversal and backslashes must be rejected
        assertThat(InfosHtmlParser.resolveSafeUri("/files/%2e%2e/secret.zip", base, true)).isNull();
        assertThat(InfosHtmlParser.resolveSafeUri("/files/a%5c..%5cb.zip", base, true)).isNull();
    }
}
