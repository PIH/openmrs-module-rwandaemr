package org.openmrs.module.rwandaemr.htmlformentry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;

import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.StringEscapeUtils;
import org.openmrs.Location;
import org.openmrs.api.context.Context;
import org.openmrs.module.htmlformentry.FormEntryContext;
import org.openmrs.module.htmlformentry.FormEntrySession;
import org.openmrs.module.htmlformentry.FormSubmissionError;
import org.openmrs.module.htmlformentry.action.FormSubmissionControllerAction;
import org.openmrs.module.htmlformentry.element.HtmlGeneratorElement;
import org.openmrs.module.htmlformentry.widget.ErrorWidget;
import org.openmrs.module.htmlformentry.widget.HiddenFieldWidget;
import org.openmrs.module.rwandaemr.queue.QueuePriority;
import org.openmrs.module.rwandaemr.queue.QueueService;

public class QueueingPatientElement implements HtmlGeneratorElement, FormSubmissionControllerAction {

    private static final String SERVICE_POINT_FIELD = "rwandaemrQueueServicePointId";
    private static final String PRIORITY_FIELD = "rwandaemrQueuePriority";

    private final String id;
    private final boolean required;
    private final boolean showPriority;
    private final List<Location> servicePoints;
    private final HiddenFieldWidget servicePointWidget;
    private final HiddenFieldWidget priorityWidget;
    private final ErrorWidget errorWidget;

    public QueueingPatientElement(FormEntryContext context, Map<String, String> attributes) {
        id = StringUtils.isBlank(attributes.get("id")) ? "queueing-patient" : attributes.get("id");
        if (!id.matches("[A-Za-z][A-Za-z0-9_-]*")) {
            throw new IllegalArgumentException("QueueingPatient widget id must be a valid HTML id");
        }
        required = "true".equalsIgnoreCase(attributes.get("required"));
        showPriority = !"false".equalsIgnoreCase(attributes.get("showPriority"));

        QueueService queueService = Context.getService(QueueService.class);
        servicePoints = queueService.getServicePointLocations();

        if (FormEntryContext.Mode.VIEW == context.getMode()) {
            servicePointWidget = null;
            priorityWidget = null;
            errorWidget = null;
        } else {
            servicePointWidget = new HiddenFieldWidget();
            priorityWidget = new HiddenFieldWidget();
            errorWidget = new ErrorWidget();
            context.registerWidget(servicePointWidget, SERVICE_POINT_FIELD);
            context.registerWidget(priorityWidget, PRIORITY_FIELD);
            context.registerErrorWidget(servicePointWidget, errorWidget);
        }
    }

    @Override
    public String generateHtml(FormEntryContext context) {
        if (FormEntryContext.Mode.VIEW == context.getMode()) {
            return renderViewMode();
        }
        StringBuilder html = new StringBuilder(errorWidget.generateHtml(context));
        html.append("<div id=\"").append(id).append("\" class=\"rwandaemr-queueing-patient\">");
        html.append(servicePointWidget.generateHtml(context));
        html.append(priorityWidget.generateHtml(context));

        // Section title
        html.append("<span class=\"rwandaemr-queueing-title\">Queueing Patient in Service</span>");

        // Service point dropdown
        html.append("<label for=\"").append(id).append("-service-point\">Service point")
                .append(required ? " *" : "").append("</label>")
                .append("<select id=\"").append(id).append("-service-point\">")
                .append("<option value=\"\">Select service point</option>");
        for (Location sp : servicePoints) {
            html.append("<option value=\"").append(sp.getId()).append("\">")
                    .append(escape(sp.getName())).append("</option>");
        }
        html.append("</select>");

        // Priority dropdown
        if (showPriority) {
            html.append("<label for=\"").append(id).append("-priority\">Priority</label>")
                    .append("<select id=\"").append(id).append("-priority\">");
            for (QueuePriority p : QueuePriority.values()) {
                String selected = p == QueuePriority.NORMAL ? " selected" : "";
                html.append("<option value=\"").append(p.name()).append("\"").append(selected).append(">")
                        .append(escape(p.getDisplayName())).append("</option>");
            }
            html.append("</select>");
        }

        html.append("</div>");
        html.append(renderStyles());
        html.append(renderScript());
        return html.toString();
    }

    @Override
    public Collection<FormSubmissionError> validateSubmission(FormEntryContext context, HttpServletRequest request) {
        List<FormSubmissionError> errors = new ArrayList<FormSubmissionError>();
        String value = StringUtils.trimToNull(request.getParameter(SERVICE_POINT_FIELD));
        if (value == null) {
            if (required && FormEntryContext.Mode.ENTER == context.getMode()) {
                errors.add(new FormSubmissionError(servicePointWidget, "Select a service point"));
            }
            return errors;
        }
        try {
            Integer servicePointId = Integer.valueOf(value);
            Location location = Context.getLocationService().getLocation(servicePointId);
            if (location == null) {
                errors.add(new FormSubmissionError(servicePointWidget, "The selected service point does not exist"));
            }
        }
        catch (NumberFormatException e) {
            errors.add(new FormSubmissionError(servicePointWidget, "Invalid service point"));
        }
        return errors;
    }

    @Override
    public void handleSubmission(FormEntrySession session, HttpServletRequest request) {
        String value = StringUtils.trimToNull(request.getParameter(SERVICE_POINT_FIELD));
        if (value != null) {
            String priorityName = StringUtils.trimToNull(request.getParameter(PRIORITY_FIELD));
            session.getSubmissionActions().addCustomFormSubmissionAction(
                    new SendPatientToQueueAction(Integer.valueOf(value), priorityName));
        }
    }

    private String renderViewMode() {
        return "<div id=\"" + id + "\" class=\"rwandaemr-queueing-patient rwandaemr-queueing-patient-view\">"
                + "<span>Queue assignment is handled during form entry.</span></div>";
    }

    private String escape(String value) {
        return StringEscapeUtils.escapeHtml4(StringUtils.defaultString(value));
    }

    private String renderStyles() {
        return "<style type=\"text/css\">"
                + "#" + id + "{box-sizing:border-box;max-width:100%;overflow:hidden;"
                + "border-left:3px solid #007fff;"
                + "border-radius:3px;padding:10px 12px;margin:6px 0}"
                + "#" + id + " .rwandaemr-queueing-title{display:block;color:#007fff;"
                + "font-weight:bold;margin-bottom:8px;font-size:13px}"
                + "#" + id + " label{display:block;font-weight:bold;margin-bottom:3px;margin-top:8px;"
                + "color:#444;font-size:12px}"
                + "#" + id + " label:first-of-type{margin-top:0}"
                + "#" + id + " select{box-sizing:border-box;padding:5px 8px;border:1px solid #c0c8c8;"
                + "border-radius:3px;background:#fff;font-size:13px}"
                + "#" + id + " select:focus{border-color:#007fff;outline:none;"
                + "box-shadow:0 0 0 2px rgba(0,127,255,0.15)}"
                + "</style>";
    }

    private String renderScript() {
        return "<script type=\"text/javascript\">(function(){"
                + "var root=document.getElementById('" + id + "');if(!root){return;}"
                + "var spHidden=root.querySelector(\"input[name='" + SERVICE_POINT_FIELD + "']\");"
                + "var prHidden=root.querySelector(\"input[name='" + PRIORITY_FIELD + "']\");"
                + "var spSelect=document.getElementById('" + id + "-service-point');"
                + "var prSelect=document.getElementById('" + id + "-priority');"
                + "if(spSelect){spSelect.addEventListener('change',function(){spHidden.value=this.value;});}"
                + "if(prSelect){prSelect.addEventListener('change',function(){prHidden.value=this.value;});}"
                + "if(prSelect&&prHidden){prHidden.value=prSelect.value;}"
                + "})();</script>";
    }
}
