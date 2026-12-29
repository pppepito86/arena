package com.olimpiici.arena.web.rest.vm;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/**
 * View Model for resending an account activation email.
 */
public class ResendActivationVM {

    @NotBlank
    @Email
    @Size(min = 5, max = 254)
    private String email;

    public ResendActivationVM() {
        // Empty constructor needed for Jackson.
    }

    public ResendActivationVM(String email) {
        this.email = email;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }
}
