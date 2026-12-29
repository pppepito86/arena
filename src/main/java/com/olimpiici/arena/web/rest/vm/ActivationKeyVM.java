package com.olimpiici.arena.web.rest.vm;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/**
 * View Model for activating a user account.
 */
public class ActivationKeyVM {

    @NotBlank
    @Size(max = 20)
    private String key;

    public ActivationKeyVM() {
        // Empty constructor needed for Jackson.
    }

    public ActivationKeyVM(String key) {
        this.key = key;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }
}
