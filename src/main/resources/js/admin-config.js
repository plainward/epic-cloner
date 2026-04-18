// Epic Cloner Admin Settings — Excluded Fields picker

AJS.toInit(function() {
    var customFieldsList = [];

    // Load all custom fields from standard Jira API
    AJS.$.ajax({
        url: AJS.contextPath() + '/rest/api/2/field',
        type: 'GET',
        dataType: 'json',
        success: function(fields) {
            for (var i = 0; i < fields.length; i++) {
                if (fields[i].custom) {
                    customFieldsList.push({
                        id: fields[i].name,
                        text: fields[i].name
                    });
                }
            }
            customFieldsList.sort(function(a, b) {
                return a.text.localeCompare(b.text);
            });
            initExcludedFieldsSelect2();
        },
        error: function() {
            // If API fails, init Select2 anyway (user can type manually)
            initExcludedFieldsSelect2();
        }
    });

    function initExcludedFieldsSelect2() {
        AJS.$('#excludedFields').auiSelect2({
            multiple: true,
            placeholder: 'Select fields to exclude...',
            createSearchChoice: function(term) {
                var t = term.trim();
                if (t) {
                    return { id: t, text: t };
                }
                return null;
            },
            initSelection: function(element, callback) {
                var val = element.val() || '';
                var items = [];
                if (val.trim()) {
                    var parts = val.split(',');
                    for (var i = 0; i < parts.length; i++) {
                        var n = parts[i].trim();
                        if (n) items.push({ id: n, text: n });
                    }
                }
                callback(items);
            },
            query: function(options) {
                var term = (options.term || '').toLowerCase();
                var filtered = [];
                for (var i = 0; i < customFieldsList.length; i++) {
                    if (!term || customFieldsList[i].text.toLowerCase().indexOf(term) >= 0) {
                        filtered.push(customFieldsList[i]);
                    }
                }
                options.callback({ results: filtered });
            }
        });
    }

    // Before form submit, serialize selected values to comma-separated string
    AJS.$('form').on('submit', function() {
        var data = AJS.$('#excludedFields').auiSelect2('data');
        var names = [];
        for (var i = 0; i < data.length; i++) {
            names.push(data[i].id);
        }
        AJS.$('#excludedFields').auiSelect2('destroy');
        AJS.$('#excludedFields').val(names.join(','));
    });
});
