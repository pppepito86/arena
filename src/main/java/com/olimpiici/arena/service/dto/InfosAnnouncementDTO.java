package com.olimpiici.arena.service.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Announcement (competition card) parsed from INFOS HTML pages, with its groups and problem ZIPs.
 */
public class InfosAnnouncementDTO {

    public String title;
    public String materialsUrl;
    public String year;
    public List<Group> groups = new ArrayList<>();

    public static class Group {
        public String label;
        public List<Problem> problems = new ArrayList<>();

        public Group() {}

        public Group(String label) {
            this.label = label;
        }
    }

    public static class Problem {
        public String name;
        public String title;
        public String zipUrl;

        public Problem() {}

        public Problem(String name, String title, String zipUrl) {
            this.name = name;
            this.title = title;
            this.zipUrl = zipUrl;
        }
    }
}
