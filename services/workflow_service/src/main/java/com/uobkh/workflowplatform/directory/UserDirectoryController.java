package com.uobkh.workflowplatform.directory;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/directory/users")
public class UserDirectoryController {
    private final UserDirectory directory;
    public UserDirectoryController(UserDirectory directory) { this.directory = directory; }

    @GetMapping
    public UserDirectory.DirectoryPage search(@RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) String cursor) {
        return directory.search(search, page, size, cursor);
    }

    @GetMapping("/{id}")
    public DirectoryUser get(@PathVariable String id) { return directory.requireAvailable(id); }
}
