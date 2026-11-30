package com.tech.orbi.config;

import com.tech.orbi.Repository.CompanyRepository;
import com.tech.orbi.Repository.RoleRepository;
import com.tech.orbi.Repository.UserRepository;
import com.tech.orbi.controller.CompanyController;
import com.tech.orbi.entity.Company;
import com.tech.orbi.entity.Role;
import com.tech.orbi.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;


import java.util.Set;

@Configuration
public class AdminUserConfig implements CommandLineRunner {

    @Value("${admin.password}")
    private String adminPassword;

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final CompanyRepository companyRepository;
    private final BCryptPasswordEncoder passwordEncoder;


    public AdminUserConfig(RoleRepository roleRepository,
                           UserRepository userRepository,
                           CompanyRepository companyRepository,
                           BCryptPasswordEncoder passwordEncoder) {
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.companyRepository = companyRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(String... args) throws Exception {

        var roleAdmin = roleRepository.findByName(Role.Values.ADMIN.name());

        Company defaultCompany = companyRepository.findByCnpj(CompanyController.DEFAULT_COMPANY_CNPJ)
                .orElseGet(() -> {
                    Company c = new Company();
                    c.setName(CompanyController.DEFAULT_COMPANY_NAME);
                    c.setCnpj(CompanyController.DEFAULT_COMPANY_CNPJ);
                    c.setAddress(CompanyController.DEFAULT_COMPANY_ADDRESS);
                    c.setCep(CompanyController.DEFAULT_COMPANY_CEP);
                    c.setStreet(CompanyController.DEFAULT_COMPANY_STREET);
                    c.setNumber(CompanyController.DEFAULT_COMPANY_NUMBER);
                    c.setDistrict(CompanyController.DEFAULT_COMPANY_DISTRICT);
                    c.setCity(CompanyController.DEFAULT_COMPANY_CITY);
                    c.setState(CompanyController.DEFAULT_COMPANY_STATE);
                    c.setLatitude(CompanyController.DEFAULT_COMPANY_LAT);
                    c.setLongitude(CompanyController.DEFAULT_COMPANY_LNG);
                    return companyRepository.save(c);
                });

        if (defaultCompany.getAddress() == null || defaultCompany.getAddress().isBlank()) {
            defaultCompany.setAddress(CompanyController.DEFAULT_COMPANY_ADDRESS);
            defaultCompany.setCep(CompanyController.DEFAULT_COMPANY_CEP);
            defaultCompany.setStreet(CompanyController.DEFAULT_COMPANY_STREET);
            defaultCompany.setNumber(CompanyController.DEFAULT_COMPANY_NUMBER);
            defaultCompany.setDistrict(CompanyController.DEFAULT_COMPANY_DISTRICT);
            defaultCompany.setCity(CompanyController.DEFAULT_COMPANY_CITY);
            defaultCompany.setState(CompanyController.DEFAULT_COMPANY_STATE);
            if (defaultCompany.getLatitude() == null) defaultCompany.setLatitude(CompanyController.DEFAULT_COMPANY_LAT);
            if (defaultCompany.getLongitude() == null) defaultCompany.setLongitude(CompanyController.DEFAULT_COMPANY_LNG);
            defaultCompany = companyRepository.save(defaultCompany);
        }

        final Company companyToAssign = defaultCompany;

        // Step 1: Find or create the admin user and ensure company is attached.
        userRepository.findByEmail("admin").ifPresentOrElse(
                user -> {
                    System.out.println("Admin user already exists.");
                    if (user.getCompany() == null) {
                        user.setCompany(companyToAssign);
                        userRepository.save(user);
                    }
                },
                () -> {
                    System.out.println("Admin user not found, creating it.");
                    var newUser = new User();
                    newUser.setName("Admin");
                    newUser.setEmail("admin");
                    newUser.setPhone("admin");
                    newUser.setPassword(passwordEncoder.encode(adminPassword));
                    newUser.setCompany(companyToAssign);

                    newUser.setRoles(Set.of(roleAdmin));
                    userRepository.save(newUser);
                }
        );

        // Attach default company to any existing user without company
        for (User u : userRepository.findAll()) {
            if (u.getCompany() == null) {
                u.setCompany(companyToAssign);
                userRepository.save(u);
            }
        }
    }
}
